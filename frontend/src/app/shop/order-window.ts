import { ChangeDetectionStrategy, Component, ElementRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { DecimalPipe, DatePipe } from '@angular/common';
import { LABEL, Product, SLUG, ShopService, TONE, TYPE, isLow, orderNo } from './shop.service';

type Tab = 'basket' | 'orders' | 'wallet';

/** The live order window. Applied to the page's own <section> so `main > section` layout rules still match. */
@Component({
  selector: 'section[appOrder]',
  imports: [DatePipe, DecimalPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './order-window.html',
})
export class OrderWindow implements OnInit {
  readonly shop = inject(ShopService);
  readonly label = LABEL;
  readonly tone = TONE;
  readonly type = TYPE;
  readonly orderNo = orderNo;
  readonly emailBad = signal(false);
  readonly passBad = signal(false);
  readonly register = signal(false);
  readonly tab = signal<Tab>('basket');
  readonly query = signal('');
  readonly category = signal('');

  readonly categories = computed(() => [...new Set(this.shop.products().map(p => p.category?.trim() || '').filter(Boolean))].sort());
  readonly visible = computed(() => {
    const q = this.query().trim().toLowerCase();
    const c = this.categories().includes(this.category()) ? this.category() : '';
    return this.shop.products().filter(p => (!c || p.category?.trim() === c)
      && (!q || (p.name + ' ' + (p.description || '') + ' ' + (p.category || '')).toLowerCase().includes(q)));
  });
  /** A photo for the shop's banner: the first product that has one. */
  readonly cover = computed(() => this.shop.products().find(p => p.imageUrl)?.imageUrl ?? '');
  readonly items = computed(() => this.shop.lines().reduce((s, l) => s + l.n, 0));

  /** The product whose popup is open, and the quantity being picked in it. */
  readonly picked = signal<Product | null>(null);
  readonly pickN = signal(1);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('pick');

  /** A suspended shop can be looked at but not ordered from. */
  readonly closed = computed(() => this.shop.venue()?.status === 'SUSPENDED');

  ngOnInit(): void { void this.shop.init(SLUG); }

  level(id: string): { text: string; tone: string; left: number } {
    const s = this.shop.stock()[id];
    if (!s || s.available <= 0) return { text: 'Sold out', tone: 'out', left: 0 };
    if (isLow(s)) return { text: 'Only ' + s.available + ' left', tone: 'low', left: s.available };
    return { text: 'Plenty', tone: 'ok', left: s.available };
  }

  open(p: Product): void {
    void this.shop.loadStock();
    this.picked.set(p);
    this.pickN.set(Math.max(1, this.shop.qty()[p.id] || 0));
    this.dialog().nativeElement.showModal();
  }

  close(): void { this.dialog().nativeElement.close(); }

  pickStep(d: number): void {
    this.pickN.update(n => Math.max(1, Math.min(this.level(this.picked()!.id).left, n + d)));
  }

  addPicked(): void {
    this.shop.setQty(this.picked()!.id, this.pickN());
    this.tab.set('basket');
    this.close();
  }

  async submit(email: string, password: string, register: boolean, emailEl: HTMLInputElement, passEl: HTMLInputElement): Promise<void> {
    const e = email.trim();
    const okEmail = /.+@.+\..+/.test(e);
    const okPass = password.length >= (register ? 8 : 1);
    this.emailBad.set(!okEmail); this.passBad.set(!okPass);
    const bad = [!okEmail && emailEl, !okPass && passEl].filter(Boolean) as HTMLInputElement[];
    if (bad.length) { bad[0].focus(); this.shop.status.set(bad.length === 1 ? 'One field needs a fix.' : bad.length + ' fields need a fix.'); return; }
    await this.shop.authenticate(e, password, register);
    if (!this.shop.token()) return;
    if (this.shop.isAdmin()) { location.assign('/admin'); return; }
    if (this.shop.isOwner()) { location.assign('/owner'); return; }
  }

  async place(): Promise<void> {
    await this.shop.placeOrder();
    if (!this.shop.lines().length) this.tab.set('orders');
  }

  async topUp(amount: number, input?: HTMLInputElement): Promise<void> {
    if (await this.shop.topUp(amount) && input) input.value = '';
  }

  reorder(o: Parameters<ShopService['reorder']>[0]): void {
    if (this.shop.reorder(o)) this.tab.set('basket');
  }

  signOut(): void {
    this.shop.signOut();
    this.tab.set('basket');
    this.shop.status.set('You are signed out.');
  }

  clock(seconds: number): string { return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0'); }
  count(o: { items: { quantity: number }[] }): number { return o.items.reduce((s, i) => s + i.quantity, 0); }
}
