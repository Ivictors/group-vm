import { Component, inject, OnInit } from '@angular/core';
import { RouterLink, RouterOutlet } from '@angular/router';
import { Router } from '@angular/router';
import { AdminAuth } from './admin-auth';

@Component({ selector: 'app-root', imports: [RouterLink, RouterOutlet], templateUrl: './app.html', styleUrl: './app.css' })
export class App implements OnInit {
  readonly auth = inject(AdminAuth);
  private readonly router = inject(Router);

  async ngOnInit(): Promise<void> {
    await this.auth.initialize();
    const route = this.auth.consumeReturn();
    if (route) await this.router.navigateByUrl(route);
  }

  logout(): void {
    void this.auth.logout();
  }
}
