import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { AdminAuth } from './admin-auth';
import { AdminProducts } from './admin-products';
import { AdminProductEditor } from './admin-product-editor';

const id = '22e19353-7501-4c4b-a943-5766bb2d5179';
const product = { id, sku: 'CHAIR-01', name: 'Chair', description: '', price: { currency: 'BRL', amount: '129.90' }, weightGrams: 4500, lengthCm: 55, widthCm: 50, heightCm: 90, status: 'DRAFT', createdAt: '2026-11-18T12:00:00Z', updatedAt: '2026-11-18T12:00:00Z', priceHistory: [{ occurredAt: '2026-11-18T12:00:00Z', actor: 'admin-subject', newAmount: '129.90' }] };

describe('Admin catalog pages', () => {
  let http: HttpTestingController;
  const auth = { ready: signal(true), authenticated: signal(true), isAdmin: signal(true), unavailable: signal(false), initialize: vi.fn(), login: vi.fn(), deny: vi.fn() };
  beforeEach(() => {
    auth.ready.set(true);
    auth.authenticated.set(true);
    auth.isAdmin.set(true);
    auth.unavailable.set(false);
    auth.initialize.mockReset().mockResolvedValue(undefined);
    auth.deny.mockReset().mockImplementation((status: number) => { auth.isAdmin.set(false); if (status === 401) auth.authenticated.set(false); });
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: AdminAuth, useValue: auth }] });
    http = TestBed.inject(HttpTestingController);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  });
  afterEach(() => http.verify());

  it('hides data and actions from visitors and users without the role', async () => {
    auth.authenticated.set(false);
    auth.isAdmin.set(false);
    const visitor = TestBed.createComponent(AdminProducts);
    visitor.detectChanges();
    await visitor.whenStable();
    visitor.detectChanges();
    expect(visitor.nativeElement.textContent).toContain('Entrar');
    expect(visitor.nativeElement.querySelector('a[href="/admin/products/new"]')).toBeNull();
    expect(http.match(() => true)).toHaveLength(0);
    visitor.destroy();

    auth.authenticated.set(true);
    const forbidden = TestBed.createComponent(AdminProductEditor);
    forbidden.detectChanges();
    await forbidden.whenStable();
    forbidden.detectChanges();
    expect(forbidden.nativeElement.textContent).toContain('Sem permissão');
    expect(forbidden.nativeElement.querySelector('form')).toBeNull();
    expect(http.match(() => true)).toHaveLength(0);
  });

  it('lists all states and supports pagination and detail navigation', async () => {
    const fixture = TestBed.createComponent(AdminProducts);
    fixture.detectChanges();
    await fixture.whenStable();
    const first = http.expectOne('/api/v1/admin/products?page=0&size=20');
    first.flush({ items: [product], page: 0, size: 20, totalElements: 21, totalPages: 2 });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('DRAFT');
    expect(fixture.nativeElement.textContent).toContain('CHAIR-01');
    expect(fixture.nativeElement.querySelector(`a[href="/admin/products/${id}"]`)).toBeTruthy();
    fixture.nativeElement.querySelector('button.next').click();
    const second = http.expectOne('/api/v1/admin/products?page=1&size=20');
    second.flush({ items: [{ ...product, status: 'ARCHIVED' }], page: 1, size: 20, totalElements: 21, totalPages: 2 });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('ARCHIVED');
  });

  it('creates a draft without actor and shows duplicate SKU before explicit retry', async () => {
    const fixture = TestBed.createComponent(AdminProductEditor);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.componentInstance.form = { sku: 'CHAIR-01', name: 'Chair', description: '', amount: '129.90', weightGrams: '4500', lengthCm: '55', widthCm: '50', heightCm: '90' };
    fixture.componentInstance.save();
    const create = http.expectOne('/api/v1/admin/products');
    expect(create.request.body.price.amount).toBe('129.90');
    expect(create.request.body).not.toHaveProperty('actor');
    create.flush({ code: 'duplicate_sku' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('SKU já existe');
    fixture.componentInstance.save();
    expect(http.match(() => true)).toHaveLength(0);
    fixture.nativeElement.querySelector('button.review').click();
    fixture.componentInstance.save();
    expect(http.match(() => true)).toHaveLength(0);
    fixture.componentInstance.form.sku = 'CHAIR-02';
    fixture.nativeElement.querySelector('button.review').click();
    fixture.componentInstance.save();
    const retry = http.expectOne('/api/v1/admin/products');
    expect(retry.request.body.sku).toBe('CHAIR-02');
    retry.flush({ ...product, sku: 'CHAIR-02' });
    expect(TestBed.inject(Router).navigateByUrl).toHaveBeenCalledWith(`/admin/products/${id}`);
  });

  it('shows backend price history, requires refresh after concurrent update, and follows lifecycle', async () => {
    const fixture = TestBed.createComponent(AdminProductEditor);
    fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne(`/api/v1/admin/products/${id}`).flush(product);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('admin-subject');
    fixture.componentInstance.form.name = 'New chair';
    fixture.componentInstance.save();
    const patch = http.expectOne(`/api/v1/admin/products/${id}`);
    expect(patch.request.body).toEqual({ name: 'New chair' });
    patch.flush({ code: 'concurrent_update' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Atualize o produto');
    fixture.componentInstance.save();
    expect(http.match(() => true)).toHaveLength(0);
    fixture.componentInstance.review();
    fixture.componentInstance.save();
    expect(http.match(() => true)).toHaveLength(0);
    fixture.nativeElement.querySelector('button.refresh').click();
    http.expectOne(`/api/v1/admin/products/${id}`).flush({ ...product, name: 'Updated elsewhere' });
    fixture.detectChanges();
    expect(fixture.componentInstance.form.name).toBe('Updated elsewhere');
    fixture.nativeElement.querySelector('button.activate').click();
    http.expectOne(`/api/v1/admin/products/${id}/activate`).flush({ ...product, status: 'ACTIVE' });
    fixture.detectChanges();
    fixture.nativeElement.querySelector('button.archive').click();
    fixture.detectChanges();
    expect(http.match(() => true)).toHaveLength(0);
    fixture.nativeElement.querySelector('button.confirm-archive').click();
    http.expectOne(`/api/v1/admin/products/${id}/archive`).flush({ ...product, status: 'ARCHIVED' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('form')).toBeNull();
  });

  it('keeps unsaved edits until they are saved before a lifecycle change', async () => {
    const fixture = TestBed.createComponent(AdminProductEditor);
    fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne(`/api/v1/admin/products/${id}`).flush(product);
    fixture.componentInstance.form.name = 'Edited chair';
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('button.activate').disabled).toBe(true);
    expect(fixture.nativeElement.querySelector('button.archive').disabled).toBe(true);
    fixture.componentInstance.activate();
    fixture.componentInstance.archive();
    expect(http.match(() => true)).toHaveLength(0);
    expect(fixture.componentInstance.form.name).toBe('Edited chair');

    fixture.componentInstance.save();
    http.expectOne(`/api/v1/admin/products/${id}`).flush({ ...product, name: 'Edited chair' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('button.activate').disabled).toBe(false);
    expect(fixture.nativeElement.querySelector('button.archive').disabled).toBe(false);
  });

  it.each([401, 403])('removes administrative actions after server %i', async status => {
    const fixture = TestBed.createComponent(AdminProducts);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne('/api/v1/admin/products?page=0&size=20').flush({}, { status, statusText: 'Denied' });
    fixture.detectChanges();
    expect(auth.deny).toHaveBeenCalledWith(status);
    expect(fixture.nativeElement.querySelector('a[href="/admin/products/new"]')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain(status === 401 ? 'Entre' : 'Sem permissão');
  });

  it('shows validation errors and a missing product without offering unsafe actions', async () => {
    const fixture = TestBed.createComponent(AdminProductEditor);
    fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne(`/api/v1/admin/products/${id}`).flush({ code: 'product_not_found' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('form')).toBeNull();
    expect(fixture.nativeElement.querySelector('button.activate')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('não encontrado');
    fixture.componentInstance.load();
    http.expectOne(`/api/v1/admin/products/${id}`).flush(product);
    fixture.componentInstance.form.name = 'Invalid elsewhere';
    fixture.componentInstance.save();
    http.expectOne(`/api/v1/admin/products/${id}`).flush({ code: 'invalid_product' }, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Dados inválidos');
  });

  it('blocks a stale lifecycle transition until product refresh', async () => {
    const fixture = TestBed.createComponent(AdminProductEditor);
    fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne(`/api/v1/admin/products/${id}`).flush(product);
    fixture.componentInstance.activate();
    http.expectOne(`/api/v1/admin/products/${id}/activate`).flush({ code: 'invalid_transition' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Atualize o produto');
    fixture.componentInstance.activate();
    expect(http.match(() => true)).toHaveLength(0);
    fixture.componentInstance.load();
    http.expectOne(`/api/v1/admin/products/${id}`).flush({ ...product, status: 'ACTIVE' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('button.activate')).toBeNull();
    fixture.componentInstance.archive();
    http.expectOne(`/api/v1/admin/products/${id}/archive`).flush({ ...product, status: 'ARCHIVED' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('form')).toBeNull();
    fixture.componentInstance.archive();
    expect(http.match(() => true)).toHaveLength(0);
  });

  it('allows editing a legacy draft with omitted shipping fields', async () => {
    const fixture = TestBed.createComponent(AdminProductEditor);
    fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne(`/api/v1/admin/products/${id}`).flush({ ...product, weightGrams: null, lengthCm: null, widthCm: null, heightCm: null });
    fixture.detectChanges();
    for (const field of ['weightGrams', 'lengthCm', 'widthCm', 'heightCm']) {
      expect(fixture.nativeElement.querySelector(`[name="${field}"]`).required).toBe(false);
    }
    fixture.componentInstance.form.name = 'Updated legacy';
    fixture.componentInstance.save();
    const patch = http.expectOne(`/api/v1/admin/products/${id}`);
    expect(patch.request.body).toEqual({ name: 'Updated legacy' });
    patch.flush({ ...product, name: 'Updated legacy' });
  });
});
