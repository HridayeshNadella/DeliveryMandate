import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { Shop, ShopService } from '../shop/shop.service';

interface ShopStat { shopId: string; orders: number; sales: number | string; fees: number | string; }
interface Line extends Shop { orders: number; sales: number; fees: number; }

/** The platform admin's view: every shop, what each sold, and what the 1% fee has earned. */
@Component({
  selector: 'app-admin',
  imports: [DecimalPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './admin-page.html',
})
export class AdminPage implements OnInit {
  readonly shop = inject(ShopService);
  readonly message = signal('');
  readonly earned = signal(0);
  readonly lines = signal<Line[]>([]);
  readonly confirming = signal<string | null>(null);
  readonly busy = signal(false);
  readonly orders = computed(() => this.lines().reduce((s, l) => s + l.orders, 0));
  readonly sales = computed(() => this.lines().reduce((s, l) => s + l.sales, 0));
  share(l: Line): number { const max = Math.max(0, ...this.lines().map(x => x.sales)); return max > 0 ? Math.max(3, Math.round(l.sales / max * 100)) : 0; }
  private timer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  ngOnInit(): void { if (this.shop.isAdmin()) this.start(); }

  private start(): void {
    void this.load();
    this.stop();
    this.timer = setInterval(() => void this.load(), 4000);
  }

  private stop(): void { if (this.timer) clearInterval(this.timer); this.timer = null; }

  private async load(): Promise<void> {
    if (!this.shop.isAdmin()) return;
    try {
      const [fees, shops] = await Promise.all([
        this.shop.api<{ balance: number; orders: number; shops: ShopStat[] }>('/admin/earnings'),
        this.shop.api<Shop[]>('/admin/shops'),
      ]);
      const by = new Map(fees.shops.map(s => [s.shopId, s]));
      this.earned.set(Number(fees.balance));
      this.lines.set(shops.map(s => ({ ...s, orders: by.get(s.id)?.orders ?? 0, sales: Number(by.get(s.id)?.sales ?? 0), fees: Number(by.get(s.id)?.fees ?? 0) })));
      this.message.set('');
    } catch (e) { this.message.set((e as Error).message); }
  }

  /** Suspending asks twice, like removing a product; reactivating does not. */
  async toggle(l: Line): Promise<void> {
    const suspend = l.status === 'ACTIVE';
    if (suspend && this.confirming() !== l.id) { this.confirming.set(l.id); return; }
    this.busy.set(true);
    try {
      await this.shop.api('/admin/shops/' + l.id + (suspend ? '/suspend' : '/activate'), { method: 'POST' });
      this.message.set(l.name + (suspend ? ' is suspended. Its customers can no longer order.' : ' is open again.'));
      await this.load();
    } catch (e) { this.message.set((e as Error).message); }
    this.confirming.set(null);
    this.busy.set(false);
  }

  async signIn(email: string, password: string): Promise<void> {
    await this.shop.authenticate(email.trim(), password, false, false);
    this.message.set(this.shop.token() ? '' : this.shop.status());
    if (this.shop.isAdmin()) this.start();
  }

  signOut(): void { this.shop.signOut(); this.stop(); this.message.set(''); }
}
