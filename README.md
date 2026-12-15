# TableHub — Portal Đặt Bàn Online & Điều Phối Đa Nhà Hàng

Repository gốc cho đồ án HK4 (Web, Backend API và Mobile App).

## Cấu trúc Monorepo

- `backend/` — Java Spring Boot 3 + MySQL 8 + Flyway (REST API & WebSocket dùng chung)
- `frontend/` — Web Portal (React + Vite)
- `mobile/` — Mobile App (Flutter — giai đoạn sau)
- `docs/` — Tài liệu kế hoạch triển khai và sơ đồ ERD (`ke-hoach-trien-khai.md`, `erd.mmd`)

## Quy ước Git cho nhóm (5 thành viên K1–K5)

- `main`: Nhánh ổn định dùng để demo/deploy.
- `develop`: Nhánh mặc định để tích hợp code hàng ngày.
- Mỗi task tạo nhánh riêng từ `develop` (ví dụ: `feat/k1-auth-jwt`, `feat/k3-booking-lock`), sau đó tạo Pull Request về `develop` để thành viên khác review trước khi merge.

## Chạy local

Cần Java 21+, Maven, Node 20+, MySQL 8 (root không mật khẩu, hoặc đặt `DB_PASSWORD`). Docker là tuỳ chọn.

```bash
# 1. Dịch vụ phụ: dùng docker compose up -d, hoặc không có Docker thì:
brew install mysql@8.4 mailpit && brew services start mysql@8.4
mailpit                                   # SMTP :1025, xem mail tại http://localhost:8025

# 2. Backend (Flyway tự tạo DB project_sem4 và seed V2) — http://localhost:8083
cd backend/TableHub && ADMIN_SEED=true mvn spring-boot:run

# 3. Web — http://localhost:5173 (Vite proxy /api và WebSocket /ws sang 8083)
cd frontend && npm install && npm run dev
```

Test backend: `cd backend/TableHub && mvn test` (chạy trên MySQL local, tự dọn dữ liệu test).

**Đăng nhập:** luồng chính là cookie refresh của K2 (`UserLoginController`, `ApiSecurityConfiguration`).
`AuthController` và `SecurityConfig` của K1 được giữ lại nhưng không còn đăng ký bean; code cần user hiện tại
dùng `RestaurantSecurityGuard.currentUser()` hoặc tham số `AuthenticatedUser` (đọc được token của luồng chính).
