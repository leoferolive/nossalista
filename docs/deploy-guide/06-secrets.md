# Secrets Kubernetes

## 1. ghcr-secret (Registry Pull Secret)

O secret `ghcr-secret` já existe no namespace `demo-api`. Precisa ser replicado para os namespaces `nossalista-dev` e `nossalista`.

```bash
# Garantir que os namespaces existem antes de copiar
kubectl apply -f k8s/dev/namespace.yaml
kubectl apply -f k8s/prod/namespace.yaml

# Copiar ghcr-secret para nossalista-dev
kubectl get secret ghcr-secret -n demo-api -o yaml \
  | sed 's/namespace: demo-api/namespace: nossalista-dev/' \
  | kubectl apply -f -

# Copiar ghcr-secret para nossalista
kubectl get secret ghcr-secret -n demo-api -o yaml \
  | sed 's/namespace: demo-api/namespace: nossalista/' \
  | kubectl apply -f -

# Verificar
kubectl get secret ghcr-secret -n nossalista-dev
kubectl get secret ghcr-secret -n nossalista
```

---

## 2. nossalista-secrets (Variáveis da Aplicação)

O deployment usa `envFrom.secretRef` para injetar todas as variáveis do secret como env vars no container.

### 2.1 Criar para nossalista-dev

```bash
kubectl create secret generic nossalista-secrets \
  -n nossalista-dev \
  --from-literal=SPRING_PROFILES_ACTIVE=dev \
  --from-literal=DATABASE_URL=jdbc:postgresql://postgres.database.svc.cluster.local:5432/nossalista_dev \
  --from-literal=DATABASE_USER=nossalista_dev \
  --from-literal=DATABASE_PASSWORD=<senha-dev> \
  --from-literal=JWT_SECRET=<secret-min-32-chars-dev> \
  --from-literal=OAUTH2_REQUEST_SIGNING_KEY=<oauth2-request-key-min-32-chars-dev> \
  --from-literal=GOOGLE_CLIENT_ID=<google-client-id> \
  --from-literal=GOOGLE_CLIENT_SECRET=<google-client-secret> \
  --from-literal=GOOGLE_LEGACY_BINDING_DEADLINE=<data-do-deploy-mais-90-dias-iso-utc> \
  --from-literal=FRONTEND_URL=http://nossalista.home
```

### 2.2 Criar para nossalista (prod)

```bash
kubectl create secret generic nossalista-secrets \
  -n nossalista \
  --from-literal=SPRING_PROFILES_ACTIVE=prod \
  --from-literal=DATABASE_URL=jdbc:postgresql://postgres.database.svc.cluster.local:5432/nossalista \
  --from-literal=DATABASE_USER=nossalista \
  --from-literal=DATABASE_PASSWORD=<senha-prod> \
  --from-literal=JWT_SECRET=<secret-min-32-chars-prod> \
  --from-literal=OAUTH2_REQUEST_SIGNING_KEY=<oauth2-request-key-min-32-chars-prod> \
  --from-literal=GOOGLE_CLIENT_ID=<google-client-id> \
  --from-literal=GOOGLE_CLIENT_SECRET=<google-client-secret> \
  --from-literal=GOOGLE_LEGACY_BINDING_DEADLINE=<data-do-deploy-mais-90-dias-iso-utc> \
  --from-literal=FRONTEND_URL=https://nossalista.leoferolive.com.br
```

> **Nota:** O mesmo `GOOGLE_CLIENT_ID` e `GOOGLE_CLIENT_SECRET` pode ser usado em ambos os ambientes, desde que os redirect URIs estejam cadastrados no Google Cloud Console (ver [12-google-oauth.md](12-google-oauth.md)).

### 2.3 Atualizar secret existente

Se o secret já existe e precisa ser atualizado:

```bash
# Deletar e recriar (mais simples)
kubectl delete secret nossalista-secrets -n nossalista-dev
kubectl create secret generic nossalista-secrets -n nossalista-dev ...

# Ou editar diretamente
kubectl edit secret nossalista-secrets -n nossalista-dev
# Os valores são base64 — usar: echo -n "valor" | base64
```

#### Adicionar `OAUTH2_REQUEST_SIGNING_KEY` a um secret existente

A chave é obrigatória: sem ela os pods falham no startup. Para incluí-la num secret já criado sem recriar as demais chaves nem alterar manifests/deployments, use `kubectl patch` com `stringData` (o Kubernetes faz o base64):

```bash
# Gerar a chave localmente (não reutilizar o valor de JWT_SECRET)
openssl rand -base64 48

# Dev
kubectl patch secret nossalista-secrets -n nossalista-dev --type merge \
  -p '{"stringData":{"OAUTH2_REQUEST_SIGNING_KEY":"<oauth2-request-key-min-32-chars-dev>"}}'

# Prod
kubectl patch secret nossalista-secrets -n nossalista --type merge \
  -p '{"stringData":{"OAUTH2_REQUEST_SIGNING_KEY":"<oauth2-request-key-min-32-chars-prod>"}}'

# Env vars de envFrom só são lidas na criação do pod: reiniciar para aplicar
kubectl rollout restart deployment/nossalista-dev -n nossalista-dev
kubectl rollout restart deployment/nossalista -n nossalista
```

> **Rotação da chave:** ao trocar `OAUTH2_REQUEST_SIGNING_KEY`, mova o valor antigo para `OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS` e defina `OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS_RETIREMENT_DEADLINE` (UTC ISO-8601, ex. `2026-01-01T12:03:00Z`, no máximo 180 s após o startup do pod) para que logins OAuth2 em andamento não quebrem. Depois do prazo, remova as duas variáveis `_PREVIOUS*` do secret (`kubectl patch ... --type json -p '[{"op":"remove","path":"/data/OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS"}]'`).

#### Definir `GOOGLE_LEGACY_BINDING_DEADLINE` no primeiro deploy com a V19

Prazo para vincular contas Google antigas pelo e-mail verificado (D-043). Calcule uma única vez, na data do deploy, e não recalcule em restarts ou deploys seguintes. Sem a variável vale o default `2027-04-01T03:00:00Z`; um valor inválido impede o startup.

```bash
# Data do deploy + 90 dias, em UTC (GNU date)
DEADLINE=$(date -u -d '+90 days' +%Y-%m-%dT%H:%M:%SZ)

kubectl patch secret nossalista-secrets -n nossalista --type merge \
  -p "{\"stringData\":{\"GOOGLE_LEGACY_BINDING_DEADLINE\":\"$DEADLINE\"}}"
```

Aplique antes do deploy, ou reinicie o deployment depois: variáveis de `envFrom` só são lidas na criação do pod. Para dev, use `-n nossalista-dev`.

---

## 3. Referência de Variáveis

| Variável | Descrição | Dev | Prod |
|----------|-----------|-----|------|
| `SPRING_PROFILES_ACTIVE` | Profile Spring Boot | `dev` | `prod` |
| `DATABASE_URL` | JDBC URL do PostgreSQL | `...nossalista_dev` | `...nossalista` |
| `DATABASE_USER` | Usuário do banco | `nossalista_dev` | `nossalista` |
| `DATABASE_PASSWORD` | Senha do banco | gerada | gerada |
| `JWT_SECRET` | Secret para assinar JWT (mín. 32 chars) | gerado | gerado diferente |
| `OAUTH2_REQUEST_SIGNING_KEY` | **Obrigatória.** Chave aleatória (HMAC-SHA256, mín. 32 bytes) para assinar o cookie da requisição OAuth2; deve ser distinta de `JWT_SECRET` | gerada | gerada diferente |
| `OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS` | Opcional. Chave anterior aceita só durante rotação (mín. 32 bytes, distinta das atuais) | vazia | vazia |
| `OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS_RETIREMENT_DEADLINE` | Opcional, exigida junto com `_PREVIOUS`. Instante UTC ISO-8601 (`...Z`) de aposentadoria da chave anterior, até 180 s após o startup | vazia | vazia |
| `GOOGLE_CLIENT_ID` | Client ID OAuth Google | compartilhado | compartilhado |
| `GOOGLE_CLIENT_SECRET` | Client Secret OAuth Google | compartilhado | compartilhado |
| `GOOGLE_LEGACY_BINDING_DEADLINE` | Opcional. Instante ISO-8601 com fuso até quando contas Google antigas podem ser vinculadas por e-mail; default `2027-04-01T03:00:00Z` | deploy + 90 dias | deploy + 90 dias |
| `FRONTEND_URL` | URL base do frontend (CORS + OAuth redirect) | `http://nossalista.home` | `https://nossalista.leoferolive.com.br` |

### Gerar JWT_SECRET e OAUTH2_REQUEST_SIGNING_KEY seguros

```bash
# Gerar string aleatória de 64 chars (adequada para HMAC-SHA256)
openssl rand -base64 48
# Rodar de novo para OAUTH2_REQUEST_SIGNING_KEY — as duas chaves devem ser diferentes
```

---

## 4. Verificação

```bash
# Listar secrets nos namespaces
kubectl get secrets -n nossalista-dev
kubectl get secrets -n nossalista

# Verificar que o deployment consegue ler o secret
kubectl describe deployment nossalista-dev -n nossalista-dev | grep -A5 "Environment"

# Ver eventos do pod (útil para diagnosticar secret não encontrado)
kubectl describe pod -l app=nossalista-dev -n nossalista-dev | grep -A10 Events
```
