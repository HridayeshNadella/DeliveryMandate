import { ChangeDetectionStrategy, Component } from '@angular/core';
import { OrderWindow } from './shop/order-window';
import { AdminPage } from './admin/admin-page';
import { OwnerPage } from './owner/owner-page';
import { Toasts } from './shop/toasts';

@Component({
  selector: 'app-root',
  imports: [OrderWindow, AdminPage, OwnerPage, Toasts],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './app.html',
  host: { style: 'display: contents' },
})
export class App {
  readonly page = location.pathname.replace(/\/+$/, '');
  /** A customer's page: /s/<shop>. */
  readonly shopPage = /^\/s\/[^/]+$/.test(this.page);
}
