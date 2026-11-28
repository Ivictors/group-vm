import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { environment } from '../environments/environment';

export interface AdminPrice { currency: 'BRL'; amount: string }
export type ProductStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED';
export interface AdminProductSummary {
  id: string;
  sku: string;
  name: string;
  price: AdminPrice;
  status: ProductStatus;
  createdAt: string;
  updatedAt: string;
}
export interface PriceRecord { occurredAt: string; actor: string; oldAmount?: string; newAmount: string }
export interface AdminProduct extends AdminProductSummary {
  description?: string;
  weightGrams?: number;
  lengthCm?: number;
  widthCm?: number;
  heightCm?: number;
  priceHistory: PriceRecord[];
}
export interface AdminProductPage {
  items: AdminProductSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
export interface CreateProductRequest {
  sku: string;
  name: string;
  description?: string;
  price: AdminPrice;
  weightGrams: number;
  lengthCm: number;
  widthCm: number;
  heightCm: number;
}
export type UpdateProductRequest = Partial<Omit<CreateProductRequest, 'sku'>>;

@Injectable({ providedIn: 'root' })
export class AdminCatalogApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.catalogApiBaseUrl}/api/v1/admin/products`;

  list(page: number) {
    return this.http.get<AdminProductPage>(this.url, { params: { page, size: 20 } });
  }

  detail(id: string) {
    return this.http.get<AdminProduct>(`${this.url}/${encodeURIComponent(id)}`);
  }

  create(payload: CreateProductRequest) {
    return this.http.post<AdminProduct>(this.url, payload);
  }

  update(id: string, payload: UpdateProductRequest) {
    return this.http.patch<AdminProduct>(`${this.url}/${encodeURIComponent(id)}`, payload);
  }

  activate(id: string) {
    return this.http.post<AdminProduct>(`${this.url}/${encodeURIComponent(id)}/activate`, null);
  }

  archive(id: string) {
    return this.http.post<AdminProduct>(`${this.url}/${encodeURIComponent(id)}/archive`, null);
  }
}
