import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, defer, from, switchMap, throwError } from 'rxjs';
import { AdminAccessError, AdminAuth } from './admin-auth';

export const adminAuthInterceptor: HttpInterceptorFn = (request, next) => {
  const url = new URL(request.url, window.location.origin);
  if (url.origin !== window.location.origin || !/^\/api\/v1\/admin\/products(?:\/|$)/.test(url.pathname)) {
    return next(request);
  }
  const auth = inject(AdminAuth);
  return defer(() => from(auth.accessToken())).pipe(
    switchMap(token => next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))),
    catchError(error => throwError(() => error instanceof AdminAccessError
      ? new HttpErrorResponse({ status: error.status, statusText: error.message, url: request.url })
      : error))
  );
};
