import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AdminCatalogApi } from './admin-catalog-api';
import { formFromProduct, productPayload } from './admin-product-form';

describe('Administrative catalog contract', () => {
  let api: AdminCatalogApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AdminCatalogApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('uses only the documented admin endpoints and preserves error codes', () => {
    const id = '22e19353-7501-4c4b-a943-5766bb2d5179';
    api.list(2).subscribe();
    const list = http.expectOne('/api/v1/admin/products?page=2&size=20');
    expect(list.request.method).toBe('GET');
    list.flush({ items: [], page: 2, size: 20, totalElements: 0, totalPages: 0 });

    api.detail(id).subscribe();
    const detail = http.expectOne(`/api/v1/admin/products/${id}`);
    expect(detail.request.method).toBe('GET');
    detail.flush({ id, priceHistory: [] });

    const create = { sku: 'CHAIR-01', name: 'Chair', price: { currency: 'BRL' as const, amount: '129.90' }, weightGrams: 4500, lengthCm: 55, widthCm: 50, heightCm: 90 };
    api.create(create).subscribe({ error: error => expect(error.error.code).toBe('duplicate_sku') });
    const post = http.expectOne('/api/v1/admin/products');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual(create);
    expect(post.request.body).not.toHaveProperty('actor');
    post.flush({ code: 'duplicate_sku' }, { status: 409, statusText: 'Conflict' });

    api.update(id, { price: { currency: 'BRL', amount: '149.90' } }).subscribe();
    const patch = http.expectOne(`/api/v1/admin/products/${id}`);
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).not.toHaveProperty('actor');
    patch.flush({ id });

    api.activate(id).subscribe();
    const activate = http.expectOne(`/api/v1/admin/products/${id}/activate`);
    expect(activate.request.method).toBe('POST');
    activate.flush({ id, status: 'ACTIVE' });

    api.archive(id).subscribe();
    const archive = http.expectOne(`/api/v1/admin/products/${id}/archive`);
    expect(archive.request.method).toBe('POST');
    archive.flush({ id, status: 'ARCHIVED' });
  });
});

describe('Admin product form payload', () => {
  const form = { sku: ' CHAIR-01 ', name: ' Chair ', description: '', amount: '129.90', weightGrams: '4500', lengthCm: '55', widthCm: '50', heightCm: '90' };
  it('preserves the exact two-decimal BRL value and has no client actor', () => {
    expect(productPayload(form, null)).toEqual({ sku: 'CHAIR-01', name: 'Chair', description: '', price: { currency: 'BRL', amount: '129.90' }, weightGrams: 4500, lengthCm: 55, widthCm: 50, heightCm: 90 });
  });
  it.each(['129.9', '129.999', '0.00', '-1.00', '1,00', '1e2', ' 1.00 '])('rejects invalid price %s rather than rounding', amount => {
    expect(() => productPayload({ ...form, amount }, null)).toThrow();
  });
  it('rejects invalid dimensions and does not include SKU in updates', () => {
    expect(() => productPayload({ ...form, weightGrams: '1.5' }, null)).toThrow();
    expect(() => productPayload({ ...form, lengthCm: '0' }, null)).toThrow();
    expect(() => productPayload({ ...form, weightGrams: '2147483648' }, null)).toThrow();
    expect(() => productPayload({ ...form, lengthCm: 'Infinity' }, null)).toThrow();
    expect(() => productPayload({ ...form, lengthCm: '9007199254740993' }, null)).toThrow();
    const original = productPayload(form, null);
    expect(productPayload({ ...form, name: 'New chair' }, original)).toEqual({ name: 'New chair' });
  });
  it('opens a migrated draft without shipping fields for completion', () => {
    const legacy = { id: 'legacy', sku: 'LEGACY-01', name: 'Old chair', price: { currency: 'BRL' as const, amount: '89.90' }, status: 'DRAFT' as const, createdAt: '', updatedAt: '', priceHistory: [] };
    expect(formFromProduct(legacy)).toEqual({ sku: 'LEGACY-01', name: 'Old chair', description: '', amount: '89.90', weightGrams: '', lengthCm: '', widthCm: '', heightCm: '' });
    expect(productPayload({ ...formFromProduct(legacy), name: 'Updated chair' }, legacy)).toEqual({ name: 'Updated chair' });
  });
});
