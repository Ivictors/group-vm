import { AdminProduct, CreateProductRequest, UpdateProductRequest } from './admin-catalog-api';

export interface ProductForm {
  sku: string;
  name: string;
  description: string;
  amount: string;
  weightGrams: string;
  lengthCm: string;
  widthCm: string;
  heightCm: string;
}

export function formFromProduct(product: AdminProduct | CreateProductRequest): ProductForm {
  return {
    sku: product.sku,
    name: product.name,
    description: product.description ?? '',
    amount: product.price.amount,
    weightGrams: product.weightGrams?.toString() ?? '',
    lengthCm: product.lengthCm?.toString() ?? '',
    widthCm: product.widthCm?.toString() ?? '',
    heightCm: product.heightCm?.toString() ?? ''
  };
}

export function productPayload(form: ProductForm, original: null): CreateProductRequest;
export function productPayload(form: ProductForm, original: AdminProduct | CreateProductRequest): UpdateProductRequest;
export function productPayload(form: ProductForm, original: AdminProduct | CreateProductRequest | null): CreateProductRequest | UpdateProductRequest {
  const sku = form.sku.trim();
  const name = form.name.trim();
  if (!sku || sku.length > 80 || !name || name.length > 160 || form.description.length > 2000
    || [sku, name, form.description].some(value => value.includes('\0'))) {
    throw new Error('Informe SKU, nome e descrição válidos.');
  }
  if (!/^(0|[1-9][0-9]*)\.[0-9]{2}$/.test(form.amount) || form.amount === '0.00' || form.amount.length > 20) {
    throw new Error('Informe o preço em reais com duas casas decimais, por exemplo 129.90.');
  }
  function weight(value: string): number {
    if (!/^[1-9][0-9]*$/.test(value) || Number(value) > 2147483647) {
      throw new Error('Informe o peso em gramas como inteiro positivo.');
    }
    return Number(value);
  }
  function length(value: string): number {
    const parsed = Number(value);
    const normalized = value.replace(/(\.\d*?)0+$/, '$1').replace(/\.$/, '');
    if (!/^(0|[1-9][0-9]*)(\.[0-9]+)?$/.test(value)
      || !Number.isSafeInteger(Number(value.split('.')[0]))
      || !Number.isFinite(parsed) || parsed <= 0 || parsed.toString() !== normalized) {
      throw new Error('Informe medidas positivas em centímetros.');
    }
    return parsed;
  }
  const current: Partial<CreateProductRequest> = {
    sku,
    name,
    description: form.description,
    price: { currency: 'BRL', amount: form.amount }
  };
  const measures = ['weightGrams', 'lengthCm', 'widthCm', 'heightCm'] as const;
  for (const key of measures) {
    const value = form[key];
    if (value === '' && original && original[key] == null) continue;
    current[key] = key === 'weightGrams' ? weight(value) : length(value);
  }
  if (!original) return current as CreateProductRequest;
  const update: UpdateProductRequest = {};
  for (const key of ['name', 'description', 'price', 'weightGrams', 'lengthCm', 'widthCm', 'heightCm'] as const) {
    if (key === 'description' && current.description === '' && original.description == null) continue;
    if (JSON.stringify(current[key]) !== JSON.stringify(original[key])) {
      Object.assign(update, { [key]: current[key] });
    }
  }
  return update;
}
