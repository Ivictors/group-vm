import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, input, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AdminAuth } from './admin-auth';
import { AdminCatalogApi, AdminProduct } from './admin-catalog-api';
import { adminError } from './admin-errors';
import { formFromProduct, ProductForm, productPayload } from './admin-product-form';
import { BrlPricePipe } from './brl-price.pipe';
import { Observable } from 'rxjs';

@Component({ selector: 'app-admin-product-editor', imports: [FormsModule, RouterLink, BrlPricePipe], templateUrl: './admin-product-editor.html' })
export class AdminProductEditor implements OnInit {
  readonly auth = inject(AdminAuth);
  private readonly api = inject(AdminCatalogApi);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  readonly id = input<string>();
  readonly product = signal<AdminProduct | null>(null);
  readonly state = signal<'loading' | 'ready' | 'missing' | 'error'>('loading');
  readonly message = signal<string | null>(null);
  readonly blocked = signal(false);
  readonly busy = signal(false);
  readonly confirmArchive = signal(false);
  readonly conflict = signal<'duplicate_sku' | 'concurrent_update' | 'invalid_transition' | null>(null);
  form: ProductForm = { sku: '', name: '', description: '', amount: '', weightGrams: '', lengthCm: '', widthCm: '', heightCm: '' };
  private original: AdminProduct | null = null;
  private submittedSku = '';

  async ngOnInit(): Promise<void> {
    await this.auth.initialize();
    if (!this.auth.isAdmin()) return;
    if (this.id()) this.load();
    else this.state.set('ready');
  }

  load(): void {
    const id = this.id() ?? this.product()?.id;
    if (!id || !this.auth.isAdmin()) return;
    this.state.set('loading');
    this.api.detail(id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: product => { this.apply(product); this.message.set(null); this.blocked.set(false); this.conflict.set(null); this.state.set('ready'); },
      error: (error: HttpErrorResponse) => {
        if (error.status === 401 || error.status === 403) this.auth.deny(error.status);
        this.message.set(adminError(error)); this.state.set(error.status === 404 ? 'missing' : 'error');
      }
    });
  }

  save(): void {
    if (!this.auth.isAdmin() || this.blocked() || this.busy() || this.product()?.status === 'ARCHIVED') return;
    try {
      const original = this.original;
      let operation: Observable<AdminProduct>;
      if (original) {
        const changes = productPayload(this.form, original);
        if (Object.keys(changes).length === 0) { this.message.set('Nenhuma alteração para salvar.'); return; }
        operation = this.api.update(original.id, changes);
      } else {
        const creation = productPayload(this.form, null);
        this.submittedSku = creation.sku;
        operation = this.api.create(creation);
      }
      this.busy.set(true);
      operation.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: product => {
          this.apply(product);
          this.message.set('Produto salvo.');
          this.conflict.set(null);
          this.busy.set(false);
          if (!original) void this.router.navigateByUrl(`/admin/products/${encodeURIComponent(product.id)}`);
        },
        error: (error: HttpErrorResponse) => {
          this.message.set(adminError(error));
          if (error.status === 401 || error.status === 403) this.auth.deny(error.status);
          this.blocked.set(error.status === 409);
          this.conflict.set(error.status === 409 ? error.error?.code ?? null : null);
          this.busy.set(false);
        }
      });
    } catch (error) {
      this.message.set(error instanceof Error ? error.message : 'Dados inválidos.');
    }
  }

  review(): void {
    if (this.conflict() !== 'duplicate_sku' || this.form.sku.trim() === this.submittedSku) return;
    this.blocked.set(false);
    this.conflict.set(null);
    this.message.set(null);
  }

  hasUnsavedChanges(): boolean {
    if (!this.original) return false;
    const saved = formFromProduct(this.original);
    return (Object.keys(saved) as (keyof ProductForm)[]).some(key => this.form[key] !== saved[key]);
  }

  activate(): void {
    const id = this.product()?.id;
    if (!id || !this.auth.isAdmin() || this.product()?.status !== 'DRAFT' || this.busy() || this.blocked() || this.hasUnsavedChanges()) return;
    this.busy.set(true);
    this.api.activate(id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: product => { this.apply(product); this.busy.set(false); this.message.set('Produto ativado.'); },
      error: (error: HttpErrorResponse) => {
        if (error.status === 401 || error.status === 403) this.auth.deny(error.status);
        this.message.set(adminError(error)); this.blocked.set(error.status === 409);
        this.conflict.set(error.status === 409 ? error.error?.code ?? null : null);
        this.busy.set(false);
      }
    });
  }

  archive(): void {
    const id = this.product()?.id;
    if (!id || !this.auth.isAdmin() || this.product()?.status === 'ARCHIVED' || this.busy() || this.blocked() || this.hasUnsavedChanges()) return;
    this.busy.set(true);
    this.api.archive(id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: product => { this.apply(product); this.busy.set(false); this.confirmArchive.set(false); this.message.set('Produto arquivado.'); },
      error: (error: HttpErrorResponse) => {
        if (error.status === 401 || error.status === 403) this.auth.deny(error.status);
        this.message.set(adminError(error)); this.blocked.set(error.status === 409);
        this.conflict.set(error.status === 409 ? error.error?.code ?? null : null);
        this.busy.set(false);
      }
    });
  }

  login(): void {
    void this.auth.login().catch(() => this.message.set('Não foi possível iniciar o login.'));
  }

  private apply(product: AdminProduct): void {
    this.product.set(product);
    this.original = product;
    this.form = formFromProduct(product);
    this.confirmArchive.set(false);
  }
}
