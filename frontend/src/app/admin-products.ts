import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { AdminAuth } from './admin-auth';
import { AdminCatalogApi, AdminProductPage } from './admin-catalog-api';
import { adminError } from './admin-errors';
import { BrlPricePipe } from './brl-price.pipe';

@Component({ selector: 'app-admin-products', imports: [RouterLink, BrlPricePipe], templateUrl: './admin-products.html' })
export class AdminProducts implements OnInit {
  readonly auth = inject(AdminAuth);
  private readonly api = inject(AdminCatalogApi);
  private readonly destroyRef = inject(DestroyRef);
  readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  readonly result = signal<AdminProductPage | null>(null);
  readonly page = signal(0);
  readonly message = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    await this.auth.initialize();
    if (this.auth.isAdmin()) this.load(0);
  }

  load(page: number): void {
    if (!this.auth.isAdmin()) return;
    this.page.set(page);
    this.state.set('loading');
    this.api.list(page).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: result => { this.result.set(result); this.state.set('ready'); },
      error: (error: HttpErrorResponse) => {
        if (error.status === 401 || error.status === 403) this.auth.deny(error.status);
        this.message.set(adminError(error)); this.state.set('error');
      }
    });
  }

  login(): void {
    void this.auth.login().catch(() => this.message.set('Não foi possível iniciar o login.'));
  }
}
