import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ShopService } from './shop.service';

/** Order notifications as popups, top right under the nav bar. */
@Component({
  selector: 'app-toasts',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="toasts" role="status" aria-live="polite">
      @for (n of shop.toasts(); track n.id) {
        <div class="toast" [class.toast--out]="n.type === 'OutOfStock'">
          <span class="toast__icon" aria-hidden="true">{{ n.type === 'OutOfStock' ? '!' : '✓' }}</span>
          <div class="toast__text"><b>{{ n.type === 'OutOfStock' ? 'Out of stock' : 'Order placed' }}</b><span>{{ n.message }}</span></div>
          <button type="button" aria-label="Dismiss notification" (click)="shop.dismiss(n.id)">×</button>
        </div>
      }
    </div>
  `,
})
export class Toasts {
  readonly shop = inject(ShopService);
}
