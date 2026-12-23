import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, signal } from '@angular/core';
import { ApiError, Order, Product, Shop, ShopService, Stock, TYPE, isLow, orderNo } from '../shop/shop.service';

interface Row extends Product { stock: number | null; capacity: number; }

const EMPTY = { name: '', category: '', description: '', price: '', stock: '', image: '' };

/** One shop owner's dashboard: their shop link, incoming orders and their own products. */
@Component({
  selector: 'app-owner',
  imports: [DatePipe, DecimalPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './owner-page.html',
})
export class OwnerPage implements OnInit {
  readonly shop = inject(ShopService);
  readonly type = TYPE;
  readonly orderNo = orderNo;
  readonly mine = signal<Shop | null>(null);
  readonly needsShop = signal(false);
  readonly signup = signal(false);
  readonly tab = signal<'orders' | 'products' | 'qr'>('orders');
  readonly rows = signal<Row[]>([]);
  readonly orders = signal<Order[]>([]);
  readonly earned = signal(0);
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly message = signal('');
  readonly removing = signal<string | null>(null);
  readonly serveError = signal<Record<string, string>>({});
  readonly editing = signal<Row | null>(null);
  readonly form = signal(EMPTY);

  /** QR codes: one preview for the shop (optionally for one table), and cards for every table. */
  readonly qrSeat = signal('');
  readonly qrImg = signal('');
  readonly tables = signal(10);
  readonly cards = signal<{ n: number; img: string }[]>([]);
  /** A phone can't open localhost, so say so until the site has a real address. */
  readonly localOnly = location.hostname === 'localhost' || location.hostname === '127.0.0.1';

  readonly link = computed(() => this.mine() ? location.origin + '/s/' + this.mine()!.slug : '');
  readonly waiting = computed(() => this.orders().filter(o => o.status === 'ACCEPTED' || o.status === 'READY').reverse());
  readonly served = computed(() => this.orders().filter(o => o.status === 'SERVED'));
  readonly low = computed(() => this.rows().filter(r => r.stock !== null && (r.stock === 0 || this.lowRow(r))));
  readonly categories = computed(() => [...new Set(this.rows().map(r => r.category?.trim() || '').filter(Boolean))].sort());
  private timer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
    effect(() => {
      const url = this.urlFor(this.qrSeat());
      if (!url) return;
      void this.png(url, 480).then(img => { if (url === this.urlFor(this.qrSeat())) this.qrImg.set(img); });
    });
  }

  /** What a QR code opens: the shop's page, with the seat filled in when there is one. */
  private urlFor(seat: string): string {
    if (!this.mine()) return '';
    const s = seat.trim();
    return this.link() + (s ? '?seat=' + encodeURIComponent(s) : '');
  }

  private async png(url: string, width: number): Promise<string> {
    const QR = (await import('qrcode')).default;
    return QR.toDataURL(url, { width, margin: 1, errorCorrectionLevel: 'M' });
  }

  /** A printable card: the QR code, the shop's name and the table, as one PNG. */
  private async cardBlob(seat: string): Promise<Blob> {
    const img = new Image();
    img.src = await this.png(this.urlFor(seat), 1120);
    await img.decode();
    const w = 800, h = 1000, canvas = document.createElement('canvas');
    canvas.width = w; canvas.height = h;
    const g = canvas.getContext('2d')!;
    g.fillStyle = '#fff'; g.fillRect(0, 0, w, h);
    g.drawImage(img, 60, 60, 680, 680);
    g.fillStyle = '#06525c'; g.textAlign = 'center';
    let size = 56;
    const name = this.mine()!.name;
    do { g.font = `600 ${size}px Geist, system-ui, sans-serif`; size -= 2; } while (g.measureText(name).width > w - 80 && size > 24);
    g.fillText(name, w / 2, 830);
    g.font = '400 34px Geist, system-ui, sans-serif';
    g.fillText(seat.trim() ? 'Table ' + seat.trim() + ' · scan to order' : 'Scan to order', w / 2, 900);
    return new Promise((ok, no) => canvas.toBlob(b => b ? ok(b) : no(new Error('Could not make the image')), 'image/png'));
  }

  async downloadQr(): Promise<void> {
    try {
      const seat = this.qrSeat().trim();
      const url = URL.createObjectURL(await this.cardBlob(seat));
      const a = document.createElement('a');
      a.href = url;
      a.download = this.mine()!.slug + (seat ? '-table-' + seat.replace(/[^\w-]+/g, '_') : '') + '-qr.png';
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 5000);
      this.message.set('QR code downloaded.');
    } catch (e) { this.message.set((e as Error).message); }
  }

  /** One card per table, each with its own QR code, then the browser's print dialog (or "save as PDF"). */
  async printCards(): Promise<void> {
    const n = Math.max(1, Math.min(100, Math.floor(this.tables()) || 1));
    this.busy.set(true);
    try {
      this.cards.set(await Promise.all(Array.from({ length: n }, async (_, i) => ({ n: i + 1, img: await this.png(this.urlFor(String(i + 1)), 360) }))));
      await new Promise(r => setTimeout(r, 150));
      window.print();
    } catch (e) { this.message.set((e as Error).message); }
    this.busy.set(false);
  }

  ngOnInit(): void { if (this.shop.isOwner()) void this.enter(); }

  pct(r: Row): number { return r.capacity > 0 && r.stock !== null ? Math.max(4, Math.min(100, Math.round(r.stock / r.capacity * 100))) : 0; }
  lowRow(r: Row): boolean { return r.stock !== null && isLow({ productId: r.id, available: r.stock, capacity: r.capacity }); }

  private stop(): void { if (this.timer) clearInterval(this.timer); this.timer = null; }

  /** After signing in: find this owner's shop, or ask them to set one up. */
  private async enter(): Promise<void> {
    try {
      this.mine.set(await this.shop.api<Shop>('/shops/mine'));
      this.needsShop.set(false);
      this.stop();
      void this.load();
      void this.poll();
      this.timer = setInterval(() => void this.poll(), 3000);
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) this.needsShop.set(true);
      else this.message.set((e as Error).message);
    }
  }

  async signIn(email: string, password: string): Promise<void> {
    await this.shop.authenticate(email.trim(), password, false, false);
    this.message.set(this.shop.token() ? '' : this.shop.status());
    if (this.shop.isOwner()) await this.enter();
  }

  /** New account: the owner account first, then the shop that goes with it. */
  async signUp(shopName: string, email: string, password: string): Promise<void> {
    if (shopName.trim().length < 2) { this.message.set('Give your shop a name.'); return; }
    if (!/.+@.+\..+/.test(email.trim())) { this.message.set('Write an email address with an @, like name@example.com.'); return; }
    if (password.length < 8) { this.message.set('Write a password of 8 characters or more.'); return; }
    await this.shop.authenticate(email.trim(), password, true, false, true);
    if (!this.shop.token()) { this.message.set(this.shop.status()); return; }
    this.message.set('');
    await this.createShop(shopName);
  }

  async createShop(name: string): Promise<void> {
    if (name.trim().length < 2) { this.message.set('Give your shop a name.'); return; }
    this.busy.set(true);
    try {
      await this.shop.api<Shop>('/shops', { method: 'POST', body: JSON.stringify({ name: name.trim() }) });
      this.message.set('');
      await this.enter();
    } catch (e) { this.needsShop.set(true); this.message.set((e as Error).message); }
    this.busy.set(false);
  }

  async copy(): Promise<void> {
    try { await navigator.clipboard.writeText(this.link()); this.message.set('Link copied.'); }
    catch { this.message.set('Select the link and copy it.'); }
  }

  signOut(): void {
    this.shop.signOut(); this.stop();
    this.mine.set(null); this.needsShop.set(false); this.rows.set([]); this.orders.set([]); this.reset(); this.message.set('');
  }

  /** New orders and stock movements arrive while the dashboard is open. */
  private async poll(): Promise<void> {
    if (!this.shop.isOwner() || !this.mine()) return;
    try {
      const [orders, wallet, levels] = await Promise.all([
        this.shop.api<Order[]>('/owner/orders'),
        this.shop.api<{ balance: number }>('/owner/wallet'),
        this.shop.api<Stock[]>('/stock-levels'),
      ]);
      this.orders.set(orders);
      this.earned.set(Number(wallet.balance));
      const by = new Map(levels.map(s => [s.productId, s]));
      this.rows.update(rows => rows.map(r => { const s = by.get(r.id); return s ? { ...r, stock: s.available, capacity: s.capacity } : r; }));
    } catch { /* the next tick tries again */ }
  }

  what(o: Order): string {
    return o.items.map(i => i.quantity + ' × ' + (this.rows().find(r => r.id === i.productId)?.name ?? 'removed item')).join(', ');
  }

  async markReady(o: Order): Promise<void> {
    this.busy.set(true);
    try {
      await this.shop.api('/owner/orders/' + o.id + '/ready', { method: 'POST' });
      this.serveError.update(e => ({ ...e, [o.id]: '' }));
      this.orders.update(os => os.map(x => x.id === o.id ? { ...x, status: 'READY' } : x));
    } catch (e) { this.serveError.update(m => ({ ...m, [o.id]: (e as Error).message })); }
    this.busy.set(false);
  }

  async serve(o: Order, input: HTMLInputElement): Promise<void> {
    const code = input.value.trim();
    const say = (m: string) => this.serveError.update(e => ({ ...e, [o.id]: m }));
    if (!/^\d{6}$/.test(code)) { say('Enter the 6-digit OTP the customer shows you.'); input.focus(); return; }
    this.busy.set(true);
    try {
      await this.shop.api('/owner/orders/' + o.id + '/serve', { method: 'POST', body: JSON.stringify({ code }) });
      say('');
      this.orders.update(os => os.map(x => x.id === o.id ? { ...x, status: 'SERVED' } : x));
    } catch (e) { say((e as Error).message); }
    this.busy.set(false);
  }

  async load(): Promise<void> {
    const shop = this.mine();
    if (!shop) return;
    this.loading.set(true);
    try {
      const [products, levels] = await Promise.all([
        this.shop.api<Product[]>('/products?shopId=' + shop.id),
        this.shop.api<Stock[]>('/stock-levels'),
      ]);
      const by = new Map(levels.map(s => [s.productId, s]));
      this.rows.set(products.map(p => ({ ...p, stock: by.get(p.id)?.available ?? null, capacity: by.get(p.id)?.capacity ?? 0 })));
    } catch (e) { this.message.set((e as Error).message); }
    this.loading.set(false);
  }

  set(key: keyof typeof EMPTY, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.form.update(f => ({ ...f, [key]: value }));
  }

  edit(row: Row): void {
    this.editing.set(row);
    this.removing.set(null);
    this.message.set('');
    this.form.set({ name: row.name, category: row.category || '', description: row.description || '', price: String(row.price), stock: row.stock === null ? '' : String(row.stock), image: row.imageUrl || '' });
  }

  reset(): void { this.editing.set(null); this.form.set(EMPTY); }

  private check(stockRequired: boolean): string {
    const { name, price, stock } = this.form();
    if (!name.trim()) return 'Give the product a name.';
    if (!price.trim() || !(Number(price) > 0)) return 'Write a price above 0.';
    if ((stockRequired || stock.trim()) && !(stock.trim() && Number.isInteger(Number(stock)) && Number(stock) >= 0)) return 'Stock is a whole number, 0 or more.';
    return '';
  }

  async submit(): Promise<void> {
    const row = this.editing();
    const bad = this.check(!row || row.stock !== null);
    if (bad) { this.message.set(bad); return; }
    const f = this.form();
    const body = JSON.stringify({ name: f.name.trim(), category: f.category.trim() || null, description: f.description.trim(), price: Number(f.price), imageUrl: f.image.trim() || null });
    this.busy.set(true);
    let saved: Product | null = null;
    try {
      saved = await this.shop.api<Product>(row ? '/products/' + row.id : '/products', { method: row ? 'PUT' : 'POST', body });
      // Stock is written only when new or edited: orders reserve stock while this page is open.
      if (f.stock.trim() && (!row || Number(f.stock) !== row.stock)) {
        await this.shop.api('/products/' + saved.id + '/stock', { method: 'PUT', body: JSON.stringify({ available: Number(f.stock) }) });
      }
      this.message.set(saved.name + (row ? ' saved.' : ' added.'));
      this.reset();
    } catch (e) {
      // A product that was created stays selected, so trying again updates it instead of adding a second one.
      if (saved && !row) this.editing.set({ ...saved, stock: null, capacity: 0 });
      this.message.set((saved ? saved.name + ' was saved, but its stock was not: ' : '') + (e as Error).message);
    }
    await this.load();
    this.busy.set(false);
  }

  async remove(row: Row): Promise<void> {
    if (this.removing() !== row.id) { this.removing.set(row.id); return; }
    this.busy.set(true);
    try {
      await this.shop.api('/products/' + row.id, { method: 'DELETE' });
      if (this.editing()?.id === row.id) this.reset();
      this.message.set(row.name + ' removed from your menu.');
      await this.load();
    } catch (e) { this.message.set((e as Error).message); }
    this.removing.set(null);
    this.busy.set(false);
  }
}
