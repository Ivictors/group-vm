import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { App } from './app';
import { AdminAuth } from './admin-auth';

describe('Administrative navigation', () => {
  const auth = { isAdmin: signal(false), initialize: vi.fn(), consumeReturn: vi.fn(), logout: vi.fn() };
  beforeEach(() => {
    auth.isAdmin.set(false);
    auth.initialize.mockReset().mockResolvedValue(undefined);
    auth.consumeReturn.mockReset().mockReturnValue(null);
    TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: AdminAuth, useValue: auth }] });
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  });

  it('hides the admin navigation from visitors', async () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('a[href="/admin"]')).toBeNull();
  });

  it('shows admin navigation after login and consumes only the return path', async () => {
    auth.isAdmin.set(true);
    auth.consumeReturn.mockReturnValue('/admin');
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('a[href="/admin"]')).toBeTruthy();
    expect(TestBed.inject(Router).navigateByUrl).toHaveBeenCalledWith('/admin');
  });
});
