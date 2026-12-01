import { HttpErrorResponse, provideHttpClient, withInterceptors, HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { AdminAccessError, AdminAuth } from './admin-auth';
import { adminAuthInterceptor } from './admin-auth-interceptor';

describe('Catalog admin bearer interception', () => {
  let http: HttpTestingController;
  let client: HttpClient;
  const auth = { accessToken: vi.fn() };
  beforeEach(() => {
    auth.accessToken.mockReset().mockResolvedValue('access-token');
    TestBed.configureTestingModule({ providers: [
      provideHttpClient(withInterceptors([adminAuthInterceptor])), provideHttpClientTesting(),
      { provide: AdminAuth, useValue: auth }
    ] });
    http = TestBed.inject(HttpTestingController);
    client = TestBed.inject(HttpClient);
  });
  afterEach(() => http.verify());

  it('never sends a bearer token to public or unrelated URLs', () => {
    client.get('/api/v1/products').subscribe();
    const publicRequest = http.expectOne('/api/v1/products');
    expect(publicRequest.request.headers.has('Authorization')).toBe(false);
    publicRequest.flush({});
    client.get('https://example.invalid/api/v1/admin/products').subscribe();
    const unrelated = http.expectOne('https://example.invalid/api/v1/admin/products');
    expect(unrelated.request.headers.has('Authorization')).toBe(false);
    unrelated.flush({});
    expect(auth.accessToken).not.toHaveBeenCalled();
  });

  it('sends only a current bearer to the admin path', async () => {
    const response = firstValueFrom(client.get('/api/v1/admin/products'));
    await Promise.resolve();
    const request = http.expectOne('/api/v1/admin/products');
    expect(request.request.headers.get('Authorization')).toBe('Bearer access-token');
    request.flush({ items: [] });
    await response;
  });

  it.each([401, 403] as const)('does not send a request for access failure %i', async status => {
    auth.accessToken.mockRejectedValue(new AdminAccessError(status));
    const response = firstValueFrom(client.post('/api/v1/admin/products', {}));
    await expect(response).rejects.toMatchObject({ status });
    expect(http.match(() => true)).toHaveLength(0);
  });
});
