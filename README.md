# Sistema de Gestión de Reservas de Eventos con Tickets

Sumativa 2 – Desarrollo Cloud Native (CDY2204). Backend Spring Boot securitizado con **Azure AD B2C** (JWT), expuesto mediante **AWS API Gateway**, con almacenamiento en **AWS S3** (+ EFS) y desplegado en **EC2** con Docker.

## Arquitectura

```
Postman ──JWT──► API Gateway (HTTP API + JWT authorizer Azure) ──► EC2:8080 ticket-service ──JWT──► storage-service:8081 ──► EFS (/mnt/efs) + S3
                         ▲                                                 ▲                                   ▲
                         └──────────── todos validan el token emitido por Azure AD B2C (issuer + firma jwks + audience)
```

| Servicio | Puerto | Responsabilidad |
|---|---|---|
| `ticket-service` | 8080 (público) | API REST de tickets: genera PDF, autorización por rol, estadísticas |
| `storage-service` | 8081 (solo red interna Docker) | Guarda en EFS y S3, descarga, elimina, lista |

Los metadatos de cada ticket se guardan como JSON en S3 (`tickets/meta/{id}.json`) y los PDF en `tickets/pdf/{eventId}/{userId}/{id}.pdf`. No se necesita base de datos.

## Endpoints

Todos exigen `Authorization: Bearer <token de Azure>`. Solo `/actuator/health` es público.

| Requisito | Método y ruta | Rol |
|---|---|---|
| Generar tickets | `POST /api/tickets` | ADMIN, CLIENTE |
| Subir tickets a S3 | `POST /api/tickets/{id}/upload` | ADMIN, CLIENTE (dueño) |
| Listar por usuario o evento | `GET /api/tickets?userId=&eventId=` | ADMIN, CLIENTE (solo los suyos) |
| Ver un ticket | `GET /api/tickets/{id}` | ADMIN, CLIENTE (dueño) |
| Descargar un ticket (PDF) | `GET /api/tickets/{id}/download` | ADMIN, CLIENTE (dueño) |
| Descargar por usuario o evento (ZIP) | `GET /api/tickets/download?userId=` o `?eventId=` | ADMIN, CLIENTE (solo los suyos) |
| Modificar detalles | `PUT /api/tickets/{id}` | ADMIN |
| Eliminar ticket | `DELETE /api/tickets/{id}` | ADMIN |
| Estadísticas de todos los eventos | `GET /api/tickets/stats` | ADMIN |
| Estadísticas de un evento | `GET /api/tickets/stats/{eventId}` | ADMIN |

Respuestas de seguridad: sin token o token inválido → **401**; token válido sin el rol necesario → **403**.

### Ejemplos de body

`POST /api/tickets`
```json
{
  "eventId": "ROCK-2026",
  "eventName": "Festival Rock Santiago",
  "eventDate": "2026-12-20",
  "buyerName": "Ana Pérez",
  "buyerEmail": "ana@correo.cl",
  "seat": "A-12",
  "price": 25000,
  "status": "VENDIDO"
}
```
`status`: `RESERVADO` (por defecto), `VENDIDO` o `CANCELADO`. Un ADMIN puede enviar `"userId"` para generar a nombre de otro usuario; para un CLIENTE el `userId` siempre sale de su token (`oid`/`sub`).

`PUT /api/tickets/{id}` (solo los campos a cambiar)
```json
{ "seat": "B-7", "status": "VENDIDO", "price": 30000 }
```

`GET /api/tickets/stats/ROCK-2026`
```json
{ "eventId": "ROCK-2026", "eventName": "Festival Rock Santiago", "totalTickets": 3,
  "vendidos": 2, "reservados": 1, "cancelados": 0, "ingresosVentas": 50000, "montoReservado": 25000 }
```

## Variables de entorno

| Variable | Servicio | Valor |
|---|---|---|
| `AZURE_ISSUER` | ambos | `issuer` del metadata OpenID del user flow |
| `AZURE_JWK_SET_URI` | ambos | `jwks_uri` del metadata OpenID |
| `AZURE_AUDIENCE` | ambos | Application (client) ID de la app en Azure |
| `AZURE_ROLE_CLAIM` | ambos | Claim con el rol (por defecto `extension_Role`) |
| `STORAGE_SERVICE_URL` | ticket | `http://storage-service:8081` |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, `AWS_REGION`, `S3_BUCKET_NAME` | storage | Credenciales de AWS Academy y bucket |

### Secrets de GitHub (Settings → Secrets and variables → Actions)

Los que ya existían: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `USER_SERVER`, `EC2_SSH_KEY`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, `AWS_REGION`, `S3_BUCKET_NAME`.

**Nuevos:** `AZURE_ISSUER`, `AZURE_JWK_SET_URI`, `AZURE_AUDIENCE`.

> Las credenciales de AWS Academy caducan con cada sesión del Learner Lab: actualiza `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` y `AWS_SESSION_TOKEN` antes de cada deploy.

## Paso 1 – Azure AD B2C (IDaaS)

1. **Tenant**: crea (o usa) un tenant de Azure AD B2C y cámbiate a ese directorio.
2. **App registration** → *New registration*:
   - Nombre: `tickets-api`. Tipo de cuenta: *Accounts in any identity provider or organizational directory (for authenticating users with user flows)*.
   - Redirect URI: *Web* → `https://jwt.ms`.
   - En *Authentication*, marca **Access tokens** e **ID tokens** (implicit flow).
   - Copia el **Application (client) ID** → será `AZURE_AUDIENCE`.
3. **User attributes** → *Add*: nombre `Role`, tipo *String*. En los tokens aparece como `extension_Role`.
4. **User flows** → *New user flow* → *Sign up and sign in* (`B2C_1_signupsignin`):
   - *User attributes*: marca `Role`, `Display Name` y `Email Address`.
   - *Application claims*: marca `Role`, `Display Name`, `Email Addresses` y `User's Object ID`.
5. **Metadata**: en el user flow, *Run user flow* → abre el enlace del metadata (`.../v2.0/.well-known/openid-configuration`) y copia:
   - `issuer` → `AZURE_ISSUER`
   - `jwks_uri` → `AZURE_JWK_SET_URI`
6. **Usuarios de prueba**: con *Run user flow* (app `tickets-api`, reply URL `https://jwt.ms`) → *Sign up now*:
   - uno con Role = `admin`
   - otro con Role = `cliente`
7. Inicia sesión con cada uno: jwt.ms muestra el token y su claim `extension_Role`. Ese token se usa en Postman como *Bearer Token*.

> Si Azure no permite crear un tenant B2C nuevo en tu suscripción, usa **Microsoft Entra External ID**: el issuer y el jwks_uri salen igual del `openid-configuration`, y el rol puede ir en un custom attribute (`AZURE_ROLE_CLAIM=extension_<appId>_Role`) o como *App role* (claim `roles`, que también se lee automáticamente).

## Paso 2 – AWS API Gateway (API Manager)

1. Consola de AWS Academy → **API Gateway** → *Create API* → **HTTP API** → *Build*.
2. **Integración**: *HTTP*, método `ANY`, URL `http://<IP-o-DNS-público-EC2>:8080`. Nombre: `tickets-api`.
3. **Rutas** (todas apuntando a esa integración):
   ```
   POST   /api/tickets
   GET    /api/tickets
   GET    /api/tickets/download
   GET    /api/tickets/stats
   GET    /api/tickets/stats/{eventId}
   GET    /api/tickets/{id}
   PUT    /api/tickets/{id}
   DELETE /api/tickets/{id}
   POST   /api/tickets/{id}/upload
   GET    /api/tickets/{id}/download
   ```
4. Stage: `$default` con *auto-deploy*.
5. **Parameter mapping** de la integración (*Integrations* → la integración → *Parameter mapping*): *All incoming requests* → `path` → *Overwrite* → `$request.path`. Así el gateway reenvía la ruta y los query params completos al EC2.
6. **Authorizer** (*Authorization* → *Manage authorizers* → *Create*):
   - Tipo **JWT**, nombre `azure-b2c`.
   - Identity source: `$request.header.Authorization`.
   - Issuer URL: el mismo `AZURE_ISSUER`.
   - Audience: el `AZURE_AUDIENCE` (client ID).
   - Adjúntalo a **todas** las rutas (*Attach authorizers to routes*).
7. Copia el **Invoke URL** (`https://xxxx.execute-api.us-east-1.amazonaws.com`): es la `baseUrl` de Postman.
8. En el *Security Group* del EC2, abre el puerto **8080** (el 8081 queda cerrado: storage-service es interno).

Resultado: sin token, el gateway responde **401** sin llegar al EC2; con token, Spring Security vuelve a validarlo y aplica los roles.

## Paso 3 – S3 y EC2

- Bucket S3 (nombre en `S3_BUCKET_NAME`), bloqueo de acceso público activado.
- EC2 con Docker y Docker Compose, EFS montado en `/mnt/efs` (o una carpeta local con ese nombre).
- Un push a `main` ejecuta `deploy.yml`: construye las imágenes, las sube a DockerHub, copia `docker-compose.yaml` al EC2, genera el `.env` con los secrets y levanta los contenedores.

## Paso 4 – Pruebas en Postman

Importa `postman/tickets-api.postman_collection.json`. Variables de la colección:

| Variable | Valor |
|---|---|
| `baseUrl` | Invoke URL del API Gateway |
| `tokenAdmin` | token del usuario con rol `admin` (desde jwt.ms) |
| `tokenCliente` | token del usuario con rol `cliente` |

Orden sugerido para la demo: generar → subir a S3 → listar → descargar PDF → descargar ZIP por evento → modificar → estadísticas → eliminar → pruebas de seguridad (sin token 401, cliente en estadísticas 403).

## Ejecutar en local

```bash
mvn clean verify                      # compila y corre los tests (no necesitan Azure ni AWS)
export AZURE_ISSUER=... AZURE_JWK_SET_URI=... AZURE_AUDIENCE=...
docker compose up                     # con las imágenes ya publicadas en DockerHub
```
