import { HttpErrorResponse } from '@angular/common/http';

export function adminError(error: HttpErrorResponse): string {
  if (error.status === 400) return 'Dados inválidos. Confira os campos e tente novamente.';
  if (error.status === 401) return 'Sessão expirada ou ausente. Entre novamente.';
  if (error.status === 403) return 'Sem permissão para administrar o catálogo.';
  if (error.status === 404) return 'Produto não encontrado. Atualize a lista.';
  if (error.status === 409 && error.error?.code === 'duplicate_sku') return 'SKU já existe. Revise o código antes de tentar novamente.';
  if (error.status === 409 && error.error?.code === 'concurrent_update') return 'O produto foi alterado por outra pessoa. Atualize o produto antes de tentar novamente.';
  if (error.status === 409 && error.error?.code === 'invalid_transition') return 'Esta mudança de estado não é permitida. Atualize o produto.';
  return 'Não foi possível concluir a operação. Tente novamente.';
}
