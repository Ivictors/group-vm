import { Routes } from '@angular/router';
import { CatalogList } from './catalog-list';
import { CatalogDetail } from './catalog-detail';
import { AdminProducts } from './admin-products';
import { AdminProductEditor } from './admin-product-editor';

export const routes: Routes = [
  { path: '', component: CatalogList },
  { path: 'products/:id', component: CatalogDetail },
  { path: 'admin', component: AdminProducts },
  { path: 'admin/products/new', component: AdminProductEditor },
  { path: 'admin/products/:id', component: AdminProductEditor },
  { path: '**', redirectTo: '' }
];
