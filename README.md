# BE — Google Authentication Backend

Spring Boot 3 backend implementing **Google Sign-In → JWT (access + refresh) → stateless authentication**, with MySQL persistence and Swagger/OpenAPI docs.

## Tech Stack

| Layer | Choice |
|---|---|
| Language | Java 21 (compiled with `--release 21`, runs on the installed JDK 26) |
| Framework | Spring Boot **3.4.5** |
| Security | Spring Security 6 + JWT (JJWT 0.12.x) |
| Persistence | Spring Data JPA + Hibernate, **MySQL 8** (default), H2 (local smoke-test) |
| Auth | Google ID token verification (`google-api-client`) |
| Docs | springdoc-openapi (Swagger UI) |
| Build | Maven (via the bundled wrapper `./mvnw`) |

> **Note on Java:** Spring Initializr now defaults to Spring Boot 4.x; this project is intentionally pinned to the latest **3.x** per spec for maximum library compatibility (springdoc, Spring Security 6, JJWT, Google client). The build targets Java 21 bytecode while running on your installed JDK 26 — the `net.bytebuddy.experimental=true` flag (wired into the Maven plugin & Surefire) lets Hibernate/ByteBuddy run on JDK 26.

---

## Project Structure

```
BE
├── src/main/java/com/company/be
│   ├── config/            OpenApiConfig (Swagger)
│   ├── controller/        AuthController
│   ├── dto/               GoogleLoginRequest, RefreshTokenRequest, LoginResponse, UserResponse
│   ├── entity/            User, RefreshToken, Role, Status
│   ├── repository/        UserRepository, RefreshTokenRepository
│   ├── security/          SecurityConfig, JwtAuthenticationFilter, JwtAuthenticationEntryPoint
│   ├── service/           GoogleAuthService, JwtService, RefreshTokenService (interfaces)
│   │   └── impl/          *Impl
│   ├── exception/         GlobalExceptionHandler, ErrorResponse, custom exceptions
│   ├── util/              JwtUtil, GoogleTokenVerifier
│   └── BeApplication.java
├── src/main/resources
│   ├── application.yml         (default: MySQL)
│   ├── application-local.yml   (local profile: in-memory H2)
│   └── db.sql                  (MySQL schema)
├── postman/BE.postman_collection.json
├── pom.xml
├── .gitignore
└── README.md
```

---

## Configuration

Edit `src/main/resources/application.yml` and replace the placeholders:

```yaml
google:
  client-id: REPLACE_WITH_GOOGLE_CLIENT_ID     # from Google Cloud Console
jwt:
  secret: REPLACE_WITH_SECURE_SECRET_KEY       # any string; it is SHA-256 → 256-bit HMAC key
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/be_db
    username: root
    password: root
```

---

## Running

### Option A — Quick start, no MySQL (in-memory H2)
```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

### Option B — With MySQL (default profile)
1. Start MySQL 8 and create the schema:
   ```bash
   mysql -u root -p < src/main/resources/db.sql
   ```
2. Run:
   ```bash
   ./mvnw spring-boot:run
   ```

App starts on **http://localhost:8080**.

- Swagger UI: **http://localhost:8080/swagger-ui/index.html**
- OpenAPI JSON: **http://localhost:8080/v3/api-docs**

---

## API Documentation

Base path: `/api/auth`

### 1. `POST /api/auth/google` — Google Login *(public)*
Request:
```json
{ "idToken": "GOOGLE_ID_TOKEN" }
```
Response `200`:
```json
{
  "accessToken": "<jwt>",
  "refreshToken": "<opaque-uuid>",
  "user": { "id": 1, "name": "Jane Doe", "email": "jane@gmail.com", "role": "USER" }
}
```

### 2. `POST /api/auth/refresh` — Refresh Access Token *(public)*
```json
{ "refreshToken": "<opaque-uuid>" }
```
Returns a new `LoginResponse` with a fresh `accessToken`.

### 3. `GET /api/auth/me` — Current User *(requires `Authorization: Bearer <accessToken>`)*
```json
{ "id": 1, "name": "Jane Doe", "email": "jane@gmail.com", "role": "USER" }
```

### 4. `POST /api/auth/logout` — Logout *(requires Bearer token)*
```json
{ "refreshToken": "<opaque-uuid>" }
```
Revokes the refresh token. Response: `{ "message": "Logged out successfully" }`.

Errors use a consistent shape:
```json
{ "status": 401, "error": "Unauthorized", "message": "...", "path": "/api/auth/me", "timestamp": "..." }
```

---

## Database

`users` and `refresh_tokens` tables — see [`src/main/resources/db.sql`](src/main/resources/db.sql). With `ddl-auto: update`, Hibernate will also create them automatically on first run against MySQL.

---

## Google Cloud Console Setup

1. Go to **https://console.cloud.google.com/** → create or select a project.
2. **APIs & Services → OAuth consent screen** → choose **External** → fill *App name*, *User support email*, *Developer contact*. Add scopes `openid`, `email`, `profile`. Add your Google account under **Test users** (while in “Testing” mode).
3. **APIs & Services → Credentials → Create Credentials → OAuth client ID**:
   - Application type: **Web application**
   - **Authorized JavaScript origins:** `http://localhost:4200` (your Angular dev server)
   - **Authorized redirect URIs:** `http://localhost:4200` (only needed for redirect-based flows)
4. Click **Create** and copy the **Client ID** (looks like `xxxxxx.apps.googleusercontent.com`).
5. Put that Client ID in:
   - Backend → `application.yml` → `google.client-id`
   - Angular → Google Sign-In init (`client_id`)
6. No client secret is needed — the backend only **verifies** the ID token’s signature & audience.

---

## Testing Google Login from an Angular Frontend

**1. Load Google Identity Services** in `index.html`:
```html
<script src="https://accounts.google.com/gsi/client" async defer></script>
```

**2. Initialize & render the button** (component):
```ts
declare const google: any;

ngOnInit() {
  google.accounts.id.initialize({
    client_id: 'YOUR_CLIENT_ID.apps.googleusercontent.com',
    callback: (resp: any) => this.onGoogleSignIn(resp),
  });
  google.accounts.id.renderButton(
    document.getElementById('googleBtn'),
    { theme: 'outline', size: 'large' }
  );
}

onGoogleSignIn(resp: { credential: string }) {
  // resp.credential is the Google ID token
  this.http.post('http://localhost:8080/api/auth/google', { idToken: resp.credential })
    .subscribe((res: any) => {
      localStorage.setItem('accessToken', res.accessToken);
      localStorage.setItem('refreshToken', res.refreshToken);
    });
}
```

**3. Attach the JWT** on subsequent calls via an `HttpInterceptor`:
```ts
const token = localStorage.getItem('accessToken');
const authReq = req.clone({ setHeaders: { Authorization: `Bearer ${token}` } });
return next.handle(authReq);
```

**4. On `401`,** call `POST /api/auth/refresh` with the stored `refreshToken`, save the new `accessToken`, and retry.

**5. Logout:** `POST /api/auth/logout` with the `refreshToken`, then clear local storage.

> CORS for `http://localhost:4200` is already enabled (see `cors.allowed-origins` in `application.yml`).

---

## Postman

Import [`postman/BE.postman_collection.json`](postman/BE.postman_collection.json). Run **Google Login** first (paste a real Google ID token) — it auto-saves `accessToken`/`refreshToken` for the other requests.
