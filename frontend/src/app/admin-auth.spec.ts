import { TestBed } from '@angular/core/testing';
import { AdminAuth, KEYCLOAK_INSTANCE } from './admin-auth';

describe('Admin OIDC session', () => {
  let auth: AdminAuth;
  const client = {
    authenticated: false,
    token: undefined as string | undefined,
    init: vi.fn(),
    login: vi.fn(),
    logout: vi.fn(),
    clearToken: vi.fn(),
    updateToken: vi.fn(),
    hasResourceRole: vi.fn()
  };

  beforeEach(() => {
    client.authenticated = false;
    client.token = undefined;
    client.init.mockReset().mockResolvedValue(false);
    client.login.mockReset().mockResolvedValue(undefined);
    client.logout.mockReset().mockResolvedValue(undefined);
    client.clearToken.mockReset();
    client.updateToken.mockReset().mockResolvedValue(false);
    client.hasResourceRole.mockReset().mockReturnValue(false);
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [{ provide: KEYCLOAK_INSTANCE, useValue: client }] });
    auth = TestBed.inject(AdminAuth);
  });

  it('initializes once using standard authorization code and S256 without public-page login', async () => {
    await Promise.all([auth.initialize(), auth.initialize()]);
    expect(client.init).toHaveBeenCalledTimes(1);
    expect(client.init).toHaveBeenCalledWith(expect.objectContaining({ flow: 'standard', pkceMethod: 'S256', checkLoginIframe: false }));
    expect(client.init.mock.calls[0][0]).not.toHaveProperty('onLoad', 'login-required');
    expect(client.login).not.toHaveBeenCalled();
  });

  it('does not grant access without a role or after failed token refresh', async () => {
    client.authenticated = true;
    client.token = 'in-memory-token';
    client.init.mockResolvedValue(true);
    await auth.initialize();
    await expect(auth.accessToken()).rejects.toMatchObject({ status: 403 });
    client.hasResourceRole.mockReturnValue(true);
    client.updateToken.mockRejectedValue(new Error('expired'));
    await expect(auth.accessToken()).rejects.toMatchObject({ status: 401 });
    expect(sessionStorage.getItem('in-memory-token')).toBeNull();
    expect(localStorage.length).toBe(0);
  });

  it('uses only a validated current token and remembers only the return route', async () => {
    client.authenticated = true;
    client.token = 'fresh-access-token';
    client.init.mockResolvedValue(true);
    client.hasResourceRole.mockReturnValue(true);
    await auth.initialize();
    expect(await auth.accessToken()).toBe('fresh-access-token');
    expect(client.updateToken).toHaveBeenCalledWith(30);
    expect(localStorage.length).toBe(0);
    await auth.login();
    expect(client.login).toHaveBeenCalledWith({ redirectUri: `${window.location.origin}/` });
    expect(sessionStorage.getItem('catalog-admin-return')).toBe('/admin');
    expect(auth.consumeReturn()).toBe('/admin');
    expect(sessionStorage.length).toBe(0);
  });

  it('denies a refreshed token when the administrator role was revoked', async () => {
    client.authenticated = true;
    client.token = 'new-token-without-role';
    client.init.mockResolvedValue(true);
    client.hasResourceRole.mockReturnValue(true);
    client.updateToken.mockImplementation(async () => {
      client.hasResourceRole.mockReturnValue(false);
      return true;
    });
    await auth.initialize();
    await expect(auth.accessToken()).rejects.toMatchObject({ status: 403 });
    expect(auth.isAdmin()).toBe(false);
  });
});
