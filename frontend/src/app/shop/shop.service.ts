import { Injectable, computed, signal } from '@angular/core';

export interface Product { id: string; name: string; description?: string; price: number | string; imageUrl?: string | null; category?: string | null; shopId?: string | null; }
export interface Shop { id: string; name: string; slug: string; status: string; }
export interface OrderItem { productId: string; quantity: number; }
export type OrderType = 'DIRECT' | 'TAKEAWAY';
export interface Order {
  id: string; status: string; orderType: OrderType; totalAmount: number | string; platformFee: number | string; createdAt: string;
  cancelSecondsLeft: number; pickupCode: string | null; items: OrderItem[]; seat: string | null; shopId: string | null;
}
export interface Stock { productId: string; available: number; capacity: number; }

export const API = (document.querySelector('meta[name="api-base"]')?.getAttribute('content') || 'http://localhost:8090').replace(/\/$/, '');
export const LABEL: Record<string, string> = { CREATED: 'Placed', AWAITING_INVENTORY: 'Placed', CONFIRMED: 'Placed', ACCEPTED: 'Confirmed', READY: 'Ready to collect', SERVED: 'Served', OUT_OF_STOCK: 'Out of stock', CANCELLED: 'Cancelled' };
export const TONE: Record<string, string> = { ACCEPTED: 'chip--ok', READY: 'chip--ok', SERVED: 'chip--ok', OUT_OF_STOCK: 'chip--out', CANCELLED: 'chip--out' };
export const TYPE: Record<string, string> = { DIRECT: 'Direct', TAKEAWAY: 'Takeaway' };
export interface Notice { id: string; orderId: string; type: string; message: string; createdAt: string; }

/** The short order number shown to customers and the shop. */
export const orderNo = (id: string) => '#' + id.slice(0, 8).toUpperCase();
/** The shop a customer opened: /s/<slug>. Empty on every other page. */
export const SLUG = decodeURIComponent(location.pathname.match(/^\/s\/([^/]+)/)?.[1] ?? '');
/** Low stock means 20% or less of what the owner last stocked. */
export const isLow = (s: Stock) => s.available > 0 && s.available <= s.capacity * 0.2;

export class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

function roleOf(token: string | null): string {
  if (!token) return '';
  try { return JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).role || ''; }
  catch { return ''; }
}

/** All calls go through the gateway. Prices, the fee and the customer are never sent: the shop decides all three. */
@Injectable({ providedIn: 'root' })
export class ShopService {
  /** The shop whose menu this page shows. */
  readonly venue = signal<Shop | null>(null);
  readonly shopError = signal('');
  /** Where the customer sits. Comes from the shop's link (?seat=12) and can be changed. */
  readonly seat = signal((new URLSearchParams(location.search).get('seat') ?? '').trim().slice(0, 20));
  readonly products = signal<Product[]>([]);
  readonly stock = signal<Record<string, Stock>>({});
  readonly loading = signal(true);
  readonly loadError = signal('');
  readonly qty = signal<Record<string, number>>({});
  readonly orderType = signal<OrderType>('TAKEAWAY');
  readonly balance = signal<number | null>(null);
  readonly token = signal<string | null>(sessionStorage.getItem('dm-token'));
  readonly orders = signal<Order[]>([]);
  readonly status = signal('');
  readonly toasts = signal<Notice[]>([]);
  /** Ticks every second, for the cancel countdowns. */
  readonly now = signal(Date.now());
  private ordersAt = Date.now();
  /** Ids already known. null until the first load after sign-in, so old notifications don't pop up again. */
  private seen: Set<string> | null = null;
  /** These only decide what the UI shows. The gateway enforces roles on every request. */
  readonly role = computed(() => roleOf(this.token()));
  readonly isAdmin = computed(() => this.role() === 'ADMIN');
  readonly isOwner = computed(() => this.role() === 'OWNER');

  readonly lines = computed(() => this.products()
    .map(p => ({ p, n: this.qty()[p.id] || 0 }))
    .filter(l => l.n > 0));
  readonly subtotal = computed(() => this.lines().reduce((s, l) => s + Math.round(Number(l.p.price) * 100) * l.n, 0) / 100);
  readonly fee = computed(() => Math.round(Math.round(this.subtotal() * 100) / 100) / 100);
  readonly total = computed(() => (Math.round(this.subtotal() * 100) + Math.round(this.fee() * 100)) / 100);
  readonly short = computed(() => Math.max(0, (Math.round(this.total() * 100) - Math.round((this.balance() ?? 0) * 100)) / 100));
  readonly canOrder = computed(() => this.lines().length > 0 && !!this.token() && this.balance() !== null && this.short() === 0);

  private poll: ReturnType<typeof setInterval> | null = null;
  private clock: ReturnType<typeof setInterval> | null = null;

  async api<T>(path: string, init: RequestInit = {}): Promise<T> {
    const token = this.token();
    const headers = { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) };
    let res: Response;
    try { res = await fetch(API + path, { ...init, headers }); }
    catch { throw new Error('The shop could not be reached. Check that the gateway is running at ' + API + '.'); }
    if (res.status === 401 && token) { this.signOut(); throw new Error('Your sign-in ended. Sign in again to continue.'); }
    if (!res.ok) {
      let msg = '';
      try {
        const b = await res.json();
        const fields = b.errors ? Object.entries(b.errors).map(([k, v]) => k + ' ' + v).join(', ') : '';
        msg = fields || b.message || b.detail || b.error || '';
      } catch { /* no body */ }
      throw new ApiError(msg || (res.status === 503 || res.status === 504 ? 'The shop is busy. Try again in a moment.' : 'The request failed (' + res.status + ').'), res.status);
    }
    return (res.status === 204 ? null : await res.json()) as T;
  }

  async init(slug: string): Promise<void> {
    this.loading.set(true);
    try {
      const v = await this.api<Shop>('/shops/' + encodeURIComponent(slug));
      this.venue.set(v);
      const [products] = await Promise.all([this.api<Product[]>('/products?shopId=' + v.id), this.loadStock()]);
      this.products.set(products); this.loadError.set('');
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) this.shopError.set('There is no shop at this link. Check the QR code on your table, or ask the staff.');
      else this.loadError.set((e as Error).message);
    }
    this.loading.set(false);
    if (this.token()) this.startSession();
  }

  async loadStock(): Promise<void> {
    try {
      const rows = await this.api<Stock[]>('/stock-levels');
      this.stock.set(Object.fromEntries(rows.map(s => [s.productId, s])));
    } catch { /* keep the last levels */ }
  }

  private startSession(): void {
    this.seen = null;
    this.refresh();
    this.stopTimers();
    this.poll = setInterval(() => this.refresh(), 2500);
    this.clock = setInterval(() => this.now.set(Date.now()), 1000);
  }

  private stopTimers(): void {
    if (this.poll) clearInterval(this.poll);
    if (this.clock) clearInterval(this.clock);
  }

  /** Orders change without the customer doing anything (the OTP arrives after the cancel window), so they are polled. */
  private refresh(): void {
    void this.loadNotices();
    void this.loadOrders();
    void this.loadWallet();
    void this.loadStock();
  }

  dismiss(id: string): void { this.toasts.update(t => t.filter(n => n.id !== id)); }

  async loadNotices(): Promise<void> {
    const token = this.token();
    if (!token) return;
    try {
      const list = await this.api<Notice[]>('/notifications');
      if (this.token() !== token) return;
      const known = this.seen;
      this.seen = new Set(list.map(n => n.id));
      if (!known) return;
      for (const n of list.filter(n => !known.has(n.id)).reverse()) {
        this.toasts.update(t => [...t, n].slice(-4));
        setTimeout(() => this.dismiss(n.id), 7000);
      }
    } catch { /* keep the last list; the next tick tries again */ }
  }

  step(id: string, d: number): void {
    const max = this.stock()[id]?.available ?? 0;
    this.qty.update(q => ({ ...q, [id]: Math.max(0, Math.min(max, 1000, (q[id] || 0) + d)) }));
  }

  setQty(id: string, n: number): void {
    this.qty.update(q => ({ ...q, [id]: Math.max(0, Math.min(this.stock()[id]?.available ?? 0, 1000, n)) }));
  }

  signOut(): void {
    this.token.set(null); sessionStorage.removeItem('dm-token');
    this.stopTimers();
    this.orders.set([]);
    this.toasts.set([]);
    this.balance.set(null);
    this.seen = null;
  }

  async authenticate(email: string, password: string, register: boolean, session = true, asOwner = false): Promise<void> {
    this.status.set('Sending');
    try {
      if (register) await this.api(asOwner ? '/auth/register-owner' : '/auth/register', { method: 'POST', body: JSON.stringify({ email, password }) });
      const t = await this.api<{ accessToken: string }>('/auth/login', { method: 'POST', body: JSON.stringify({ email, password }) });
      this.token.set(t.accessToken); sessionStorage.setItem('dm-token', t.accessToken);
      this.status.set(register ? 'Account created. You are signed in.' : 'You are signed in.');
      if (session) this.startSession();
    } catch (e) { this.status.set((e as Error).message); }
  }

  async loadWallet(): Promise<void> {
    const token = this.token();
    if (!token) return;
    try {
      const w = await this.api<{ balance: number }>('/wallet');
      if (this.token() === token) this.balance.set(Number(w.balance));
    } catch { /* the next tick tries again */ }
  }

  async topUp(amount: number): Promise<boolean> {
    if (!(amount >= 1 && amount <= 100000)) { this.status.set('Enter an amount from 1 to 100,000.'); return false; }
    try {
      const w = await this.api<{ balance: number }>('/wallet/topup', { method: 'POST', body: JSON.stringify({ amount }) });
      this.balance.set(Number(w.balance));
      this.status.set(amount.toFixed(2) + ' added to your wallet.');
      return true;
    } catch (e) { this.status.set((e as Error).message); return false; }
  }

  async placeOrder(): Promise<void> {
    const items = this.lines().map(l => ({ productId: l.p.id, quantity: l.n }));
    if (!items.length) return;
    this.status.set('Placing your order');
    try {
      await this.api<Order>('/orders', { method: 'POST', body: JSON.stringify({ items, orderType: this.orderType(), seat: this.seat().trim() || null }) });
      this.qty.set({});
      this.status.set('Order placed.');
      void this.loadWallet();
      await this.loadOrders();
    } catch (e) { this.status.set((e as Error).message); }
  }

  async loadOrders(): Promise<void> {
    const token = this.token();
    if (!token) return;
    try {
      const os = await this.api<Order[]>('/orders');
      if (this.token() !== token) return;
      this.ordersAt = Date.now();
      this.now.set(this.ordersAt);
      this.orders.set([...os].sort((a, b) => +new Date(b.createdAt) - +new Date(a.createdAt)).slice(0, 15));
    } catch { /* keep the last list; the next tick tries again */ }
  }

  /** Seconds left to cancel, counted down locally between polls. */
  secondsLeft(o: Order): number {
    return Math.max(0, o.cancelSecondsLeft - Math.floor((this.now() - this.ordersAt) / 1000));
  }

  async cancel(o: Order): Promise<void> {
    try {
      await this.api('/orders/' + o.id + '/cancel', { method: 'POST' });
      this.status.set('Order cancelled. Your money is back in your wallet.');
    } catch (e) { this.status.set((e as Error).message); }
    void this.loadOrders();
    void this.loadWallet();
  }

  /** Fills the basket with a past order's items, as far as they are still sold and in stock. */
  reorder(o: Order): boolean {
    const q: Record<string, number> = {};
    let missed = 0;
    for (const i of o.items) {
      const known = this.products().some(p => p.id === i.productId);
      const n = known ? Math.min(i.quantity, this.stock()[i.productId]?.available ?? 0) : 0;
      if (n > 0) q[i.productId] = (q[i.productId] || 0) + n;
      if (n < i.quantity) missed++;
    }
    if (!Object.keys(q).length) { this.status.set('Nothing from that order is available right now.'); return false; }
    this.qty.set(q);
    this.orderType.set(o.orderType);
    this.status.set(missed ? 'Added to your basket. Some items have less stock now, so check the quantities.' : 'Added to your basket.');
    return true;
  }
}
