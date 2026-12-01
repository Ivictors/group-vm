import { inject, Injectable, InjectionToken, signal } from '@angular/core';
import Keycloak from 'keycloak-js';
import { environment } from '../environments/environment';

export const KEYCLOAK_INSTANCE = new InjectionToken<Keycloak | null>('catalog OIDC client', {
  providedIn: 'root',
  factory: () => environment.oidc ? new Keycloak(environment.oidc) : null
});

export class AdminAccessError extends Error {
  constructor(readonly status: 401 | 403) {
    super(status === 401 ? 'Sign in again.' : 'Catalog administration is not permitted.');
  }
}

@Injectable({ providedIn: 'root' })
export class AdminAuth {
  private readonly client = inject(KEYCLOAK_INSTANCE);
  private initial: Promise<void> | null = null;
  readonly ready = signal(false);
  readonly authenticated = signal(false);
  readonly isAdmin = signal(false);
  readonly unavailable = signal(false);

  initialize(): Promise<void> {
    if (!this.initial) {
      this.initial = this.start();
    }
    return this.initial;
  }

  private async start(): Promise<void> {
    if (!this.client) {
      this.unavailable.set(true);
      this.ready.set(true);
      return;
    }
    try {
      await this.client.init({ flow: 'standard', pkceMethod: 'S256', checkLoginIframe: false });
      this.authenticated.set(Boolean(this.client.authenticated));
      this.isAdmin.set(Boolean(this.client.authenticated && this.client.hasResourceRole('catalog_admin', 'catalog-service')));
      this.unavailable.set(false);
    } catch {
      this.authenticated.set(false);
      this.isAdmin.set(false);
      this.unavailable.set(true);
      this.initial = null;
    } finally {
      this.ready.set(true);
    }
  }

  async accessToken(): Promise<string> {
    await this.initialize();
    if (!this.client?.authenticated) { this.deny(401); throw new AdminAccessError(401); }
    try {
      await this.client.updateToken(30);
    } catch {
      this.deny(401);
      throw new AdminAccessError(401);
    }
    if (!this.client.token || !this.client.authenticated) { this.deny(401); throw new AdminAccessError(401); }
    const admin = this.client.hasResourceRole('catalog_admin', 'catalog-service');
    this.isAdmin.set(admin);
    if (!admin) throw new AdminAccessError(403);
    return this.client.token;
  }

  deny(status: number): void {
    this.isAdmin.set(false);
    if (status === 401) {
      this.client?.clearToken();
      this.authenticated.set(false);
    }
  }

  async login(): Promise<void> {
    await this.initialize();
    if (!this.client) throw new AdminAccessError(401);
    sessionStorage.setItem('catalog-admin-return', '/admin');
    await this.client.login({ redirectUri: `${window.location.origin}/` });
  }

  consumeReturn(): string | null {
    const route = sessionStorage.getItem('catalog-admin-return');
    sessionStorage.removeItem('catalog-admin-return');
    return route === '/admin' ? route : null;
  }

  async logout(): Promise<void> {
    if (!this.client) return;
    await this.client.logout({ redirectUri: `${window.location.origin}/` });
  }
}
