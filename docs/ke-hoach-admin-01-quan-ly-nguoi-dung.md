# Kế hoạch triển khai Admin Panel – 01. Quản lý người dùng (User Management)

> Repo: `tranductrung04/kallo-backend` · đối chiếu tại commit `58aae0e` · ngày lập: 29/11/2026

## Mục lục

1. [Phạm vi](#1-phạm-vi)
2. [Hiện trạng](#2-hiện-trạng)
3. [Quyết định thiết kế](#3-quyết-định-thiết-kế)
4. [Cơ sở dữ liệu](#4-cơ-sở-dữ-liệu)
5. [Đặc tả API](#5-đặc-tả-api)
6. [Bảo mật](#6-bảo-mật)
7. [Nhật ký thao tác](#7-nhật-ký-thao-tác-audit-log)
8. [Cấu trúc mã nguồn](#8-cấu-trúc-mã-nguồn)
9. [Giao diện Admin](#9-giao-diện-admin)
10. [Các bước triển khai](#10-các-bước-triển-khai)
11. [Kiểm thử](#11-kiểm-thử)
12. [Triển khai và vận hành](#12-triển-khai-và-vận-hành)
13. [Tiêu chí hoàn thành](#13-tiêu-chí-hoàn-thành)
14. [Điểm cần bạn chốt](#14-điểm-cần-bạn-chốt)

---

## 1. Phạm vi

### Trong phạm vi

| Mã | Chức năng | Use case (cho biểu đồ) |
|---|---|---|
| UM-01 | Danh sách, tìm kiếm, lọc người dùng | View User List, Search Users, Filter Users |
| UM-02 | Chi tiết tài khoản, thiết bị, phiên đăng nhập | View User Details, View Devices, View Sessions |
| UM-03 | Khóa/mở khóa, thu hồi phiên | Lock Account, Unlock Account, Revoke Sessions |
| UM-04 | Gửi lại email xác thực, gửi mã đặt lại mật khẩu | Resend Verification Email, Send Password Reset Code |
| UM-05 | Gán/gỡ quyền admin | Assign Role |

### Ngoài phạm vi

- Admin tạo hoặc xóa tài khoản.
- Admin sửa hồ sơ hoặc đặt mật khẩu hộ người dùng.
- Xem dữ liệu sức khỏe (cân nặng, bệnh lý, dị ứng, nhật ký ăn, nội dung chat).
- Phân quyền nhiều cấp (super admin, support...).

---

## 2. Hiện trạng

### 2.1. Phần dùng lại được

| Thành phần | Vị trí | Ghi chú |
|---|---|---|
| `User` (role, status, emailVerified, authProvider) | `model/auth/User.java` | `Role`: USER, ADMIN · `UserStatus`: ACTIVE, DISABLED |
| Bảo vệ `/api/admin/**` | `config/SecurityConfig.java` | Yêu cầu ROLE_ADMIN và email đã xác thực |
| Thu hồi refresh token | `RefreshTokenRepository.revokeByUser`, `revokeByFamily` | |
| Gửi lại mã xác thực | `EmailVerificationService.resend(userId)` | Đã có giới hạn tần suất |
| Gửi mã đặt lại mật khẩu | `PasswordResetService.requestReset(email)` | Bị giới hạn thì **im lặng bỏ qua** |
| Khóa dòng user | `UserRepository.findByIdForUpdate` | |
| Định dạng trả về | `ApiResponse`, `PageResponse`, `BusinessException`, `ErrorCode` | `page` bắt đầu từ 0 |
| Kiểm tra DISABLED | login, Google login, refresh, WebSocket CONNECT | |
| `pg_trgm` | `V1__init_schema.sql` | Đã bật sẵn |

### 2.2. Lỗ hổng và thiếu sót phát hiện khi đọc code

Các mục này rút ra từ việc đọc mã, chưa chạy thử để tái hiện. Nên viết test tái hiện trước khi sửa.

| # | Mức độ | Vấn đề | Hệ quả |
|---|---|---|---|
| G1 | **Nghiêm trọng** | `POST /api/auth/verify-email` không kiểm tra `status`. Với email đã xác thực, `verify()` return sớm rồi `verifyEmail()` vẫn cấp access token mới. | Người bị khóa còn access token có thể gọi với mã 6 số bất kỳ để **gia hạn token vô thời hạn**. Chức năng khóa mất tác dụng. |
| G2 | **Nghiêm trọng** | `changePassword()` không kiểm tra `status` | Người bị khóa (tài khoản có mật khẩu) đổi mật khẩu để lấy cặp token mới |
| G3 | Cao | Access token là JWT stateless, sống 15 phút | Khóa hoặc gỡ quyền không có hiệu lực ngay |
| G4 | Cao | `max-login-attempts`, `lock-duration` có cấu hình nhưng không được dùng ở đâu | Không chống dò mật khẩu, kể cả tài khoản admin |
| G5 | Trung bình | CORS cho phép mọi origin kèm credentials | Cần giới hạn trước khi có admin web |
| G6 | Trung bình | Cột `refresh_tokens.device_info` không bao giờ được ghi | Màn hình phiên đăng nhập không biết thiết bị nào |
| G7 | Thấp | `RefreshTokenRepository.deleteExpired` không được gọi | Bảng `refresh_tokens` phình dần |
| G8 | Thiếu | Chưa có audit log, chưa có tài khoản admin đầu tiên | |

> **G1 và G2 phải sửa trước**, nếu không UM-03 không đạt yêu cầu.

---

## 3. Quyết định thiết kế

| # | Quyết định | Lý do |
|---|---|---|
| D1 | Giữ 2 role `USER`, `ADMIN` | Đủ cho giai đoạn đầu |
| D2 | Request vào `/api/admin/**` và `/actuator/**` kiểm tra lại role + status **từ DB** | Gỡ quyền hoặc khóa admin có hiệu lực ngay. Lưu lượng admin thấp nên chi phí không đáng kể. |
| D3 | Dùng mốc thu hồi trong Redis để vô hiệu access token của người dùng thường | Khóa có hiệu lực ngay mà không phải truy vấn DB mỗi request |
| D4 | Khóa tài khoản = đổi status + thu hồi refresh token + đặt mốc thu hồi + xóa device token + đóng WebSocket | Cắt mọi đường truy cập và thông báo đẩy |
| D5 | Đổi role = thu hồi toàn bộ phiên, bắt đăng nhập lại | Claim `role` nằm trong JWT |
| D6 | Admin không được tự khóa, tự gỡ quyền, tự thu hồi phiên qua API admin | Tránh tự khóa mình |
| D7 | Hệ thống luôn còn ít nhất 1 admin đang hoạt động | Kể cả khi admin tự xóa tài khoản |
| D8 | Admin không bao giờ thấy mật khẩu, mã OTP, token | Chỉ kích hoạt việc gửi email |
| D9 | Khóa/mở khóa và đổi role bắt buộc nhập lý do | Phục vụ truy vết |

**Phương án thay thế cho D3:** kiểm tra `status` từ DB ở mọi request. Đơn giản hơn, đổi lại thêm 1 truy vấn theo khóa chính mỗi request.

---

## 4. Cơ sở dữ liệu

File mới: `src/main/resources/db/migration/V3__admin_user_management.sql`

```sql
CREATE TABLE admin_audit_logs (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id    UUID        NOT NULL,   -- không đặt FK để log còn lại khi user bị xóa
    action      VARCHAR(50) NOT NULL,
    target_type VARCHAR(30) NOT NULL,
    target_id   UUID        NOT NULL,
    reason      VARCHAR(500),
    metadata    JSONB       NOT NULL DEFAULT '{}'::jsonb,
    ip_address  VARCHAR(45),
    request_id  VARCHAR(100),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_admin_audit_target ON admin_audit_logs (target_type, target_id, created_at DESC);
CREATE INDEX idx_admin_audit_actor  ON admin_audit_logs (actor_id, created_at DESC);
CREATE INDEX idx_admin_audit_time   ON admin_audit_logs (created_at DESC);

-- Phục vụ lọc và tìm kiếm người dùng
CREATE INDEX idx_users_created_at        ON users (created_at DESC, id);
CREATE INDEX idx_users_email_trgm        ON users USING gin (lower(email) gin_trgm_ops);
CREATE INDEX idx_users_display_name_trgm ON users USING gin (lower(display_name) gin_trgm_ops);
```

Không cần thêm cột vào `users`. Hibernate đang để `ddl-auto: validate`, nên entity `AdminAuditLog` phải khớp bảng (cột `metadata` dùng `@JdbcTypeCode(SqlTypes.JSON)`).

---

## 5. Đặc tả API

### 5.1. Tổng hợp

| Method | Endpoint | Chức năng | Thành công |
|---|---|---|---|
| GET | `/api/admin/users` | Danh sách, tìm kiếm, lọc | 200 |
| GET | `/api/admin/users/{id}` | Chi tiết tài khoản | 200 |
| GET | `/api/admin/users/{id}/devices` | Thiết bị | 200 |
| GET | `/api/admin/users/{id}/sessions` | Phiên đăng nhập | 200 |
| PATCH | `/api/admin/users/{id}/status` | Khóa/mở khóa | 200 |
| DELETE | `/api/admin/users/{id}/sessions/{familyId}` | Thu hồi 1 phiên | 204 |
| POST | `/api/admin/users/{id}/sessions/revoke-all` | Thu hồi mọi phiên | 204 |
| POST | `/api/admin/users/{id}/verification-email` | Gửi lại mã xác thực | 202 |
| POST | `/api/admin/users/{id}/password-reset` | Gửi mã đặt lại mật khẩu | 202 |
| PATCH | `/api/admin/users/{id}/role` | Gán/gỡ admin | 200 |
| GET | `/api/admin/audit-logs` | Lịch sử thao tác | 200 |

### 5.2. UM-01: Danh sách người dùng

`GET /api/admin/users`

| Tham số | Kiểu | Mặc định | Mô tả |
|---|---|---|---|
| `q` | string, tối đa 100 | | Chứa trong email hoặc tên, không phân biệt hoa thường |
| `status` | ACTIVE, DISABLED | | |
| `role` | USER, ADMIN | | |
| `authProvider` | LOCAL, GOOGLE | | **Cách đăng ký ban đầu** |
| `googleLinked` | boolean | | Đã liên kết Google hay chưa |
| `emailVerified` | boolean | | |
| `createdFrom`, `createdTo` | `yyyy-MM-dd` | | Tính cả 2 đầu, theo múi giờ `Asia/Ho_Chi_Minh` |
| `page` | int ≥ 0 | 0 | |
| `size` | 1–100 | 20 | |
| `sort` | `createdAt`, `email`, `displayName` + `,asc` hoặc `,desc` | `createdAt,desc` | Chỉ nhận danh sách cho phép |

Về `authProvider`: tài khoản đăng ký bằng email rồi liên kết Google vẫn giữ `LOCAL`. Vì vậy cần thêm `googleLinked` và hiển thị cả `hasPassword`.

```json
{
  "success": true,
  "data": {
    "items": [
      {
        "id": "7b0c...",
        "email": "an@example.com",
        "displayName": "Nguyễn An",
        "role": "USER",
        "status": "ACTIVE",
        "emailVerified": true,
        "authProvider": "LOCAL",
        "googleLinked": false,
        "createdAt": "2026-10-02T03:11:00Z"
      }
    ],
    "page": 0, "size": 20, "totalElements": 1, "totalPages": 1
  },
  "error": null
}
```

**Cài đặt**

- `UserRepository` kế thừa thêm `JpaSpecificationExecutor<User>`, tạo `UserSpecifications`.
- Escape `%`, `_`, `\` trong `q`.
- `createdFrom` → `>= đầu ngày`; `createdTo` → `< đầu ngày kế tiếp`. `createdFrom > createdTo` trả `INVALID_TIME_RANGE`.
- Luôn thêm `id` làm khóa sắp xếp phụ để phân trang ổn định.

### 5.3. UM-02: Chi tiết, thiết bị, phiên

**`GET /api/admin/users/{id}`**

Trả về các trường của danh sách, cộng thêm:

| Trường | Nguồn |
|---|---|
| `avatarUrl` | presigned URL từ `StorageService` |
| `hasPassword` | `passwordHash != null` |
| `timezone`, `updatedAt` | `users` |
| `profileCompleted` | `ProfileStatusProvider` |
| `activeSessionCount` | đếm `family_id` còn hiệu lực |
| `deviceCount` | `device_tokens` |
| `lastTokenIssuedAt` | `max(refresh_tokens.created_at)`, chỉ là số liệu gần đúng cho "hoạt động gần nhất" |

Không trả: `passwordHash`, `googleSub`, dữ liệu sức khỏe.

**`GET /api/admin/users/{id}/devices`**

`id`, `platform`, `locale`, `appVersion`, `lastSeenAt`, `createdAt`, `tokenSuffix` (6 ký tự cuối). Không trả FCM token đầy đủ.

**`GET /api/admin/users/{id}/sessions`**

Mỗi phiên là một `family_id`, vì mỗi lần refresh sinh một dòng mới. Chỉ trả phiên còn token chưa thu hồi và chưa hết hạn.

```sql
SELECT family_id,
       min(created_at) AS started_at,
       max(created_at) AS last_refreshed_at,
       max(expires_at) FILTER (WHERE revoked_at IS NULL) AS expires_at,
       (array_agg(device_info ORDER BY created_at DESC))[1] AS device_info
FROM refresh_tokens
WHERE user_id = :userId
GROUP BY family_id
HAVING bool_or(revoked_at IS NULL AND expires_at > now())
ORDER BY last_refreshed_at DESC;
```

Sau khi bật job dọn token hết hạn (G7), `started_at` chỉ còn là mốc sớm nhất còn lưu.

**Ghi `device_info` (sửa G6)**

- App gửi header `X-Device-Info`, ví dụ `Android 15; Pixel 8; Kallo 1.2.0`. Nếu thiếu thì lấy `User-Agent`.
- Cắt còn tối đa 255 ký tự.
- Ghi tại register, login, Google login, đổi mật khẩu, refresh.
- Phiên cũ hiển thị "Không rõ thiết bị".
- Cần sửa nhỏ ở `kallo-frontend`.

### 5.4. UM-03: Khóa, mở khóa, thu hồi phiên

**`PATCH /api/admin/users/{id}/status`**

```json
{ "status": "DISABLED", "reason": "Spam lời mời kết bạn" }
```

`status` bắt buộc; `reason` bắt buộc, 5–500 ký tự.

Luồng khóa:

1. Mở transaction, khóa dòng các admin đang hoạt động (xem 6.3).
2. `findByIdForUpdate(id)`, không có thì `USER_NOT_FOUND`.
3. `id` trùng admin đang thao tác thì `CANNOT_MODIFY_SELF`.
4. Đã đúng trạng thái yêu cầu thì trả 200, không ghi log (idempotent).
5. `status = DISABLED`.
6. `refreshTokens.revokeByUser(id, now)`.
7. Xóa toàn bộ `device_tokens` của user.
8. Ghi audit `USER_DISABLED`.
9. **Sau khi commit:** đặt mốc thu hồi Redis, đóng WebSocket.

Mở khóa: đặt `ACTIVE`, ghi `USER_ENABLED`. Không khôi phục phiên cũ; người dùng đăng nhập lại và app đăng ký lại thiết bị (cần kiểm tra frontend có làm việc này).

Việc cần làm kèm theo:

- `NotificationPushListener` / `PushDispatcher`: kiểm tra không gửi đẩy cho user `DISABLED` (hiện chỉ reminder và leaderboard có lọc `ACTIVE`).
- Thêm `closeAll(userId)` vào `WebSocketSessionRegistry`.
- Thêm `@DynamicUpdate` cho `User`, để luồng khác đang giữ bản cũ không ghi đè `status` khi lưu.

**`DELETE /api/admin/users/{id}/sessions/{familyId}`**

- Phải kiểm tra `familyId` thuộc đúng user, sai thì `SESSION_NOT_FOUND`.
- Gọi `revokeByFamily`, ghi audit `SESSION_REVOKED`.
- Giới hạn: JWT hiện không chứa `family_id`, nên access token của phiên đó còn dùng được tối đa 15 phút. Giao diện phải ghi rõ.

**`POST /api/admin/users/{id}/sessions/revoke-all`**

- Thu hồi mọi refresh token, đặt mốc thu hồi, đóng WebSocket. Hiệu lực ngay.
- Ghi audit `ALL_SESSIONS_REVOKED`.

### 5.5. UM-04: Email xác thực và đặt lại mật khẩu

**`POST /api/admin/users/{id}/verification-email`**

1. User không tồn tại: `USER_NOT_FOUND`. Phải kiểm tra trước, vì `resend()` ném `UNAUTHORIZED` và admin web có thể hiểu nhầm là mình hết phiên.
2. User bị khóa: `TARGET_ACCOUNT_DISABLED`.
3. Gọi `EmailVerificationService.resend(id)`. Có thể trả `EMAIL_ALREADY_VERIFIED` hoặc `TOO_MANY_REQUESTS`.
4. Ghi audit `VERIFICATION_EMAIL_SENT`.

**`POST /api/admin/users/{id}/password-reset`**

1. Kiểm tra tồn tại và không bị khóa.
2. Tài khoản chỉ có Google (`passwordHash == null`): `PASSWORD_NOT_SET`.
3. Thêm `PasswordResetService.requestResetByAdmin(user)`: dùng chung logic sinh mã nhưng **ném `TOO_MANY_REQUESTS`** thay vì im lặng.
4. Ghi audit `PASSWORD_RESET_SENT`.

Lưu ý:

- Email gửi bất đồng bộ, nên 202 nghĩa là "đã đưa vào hàng gửi", không đảm bảo đã đến. Giao diện ghi "Đã yêu cầu gửi".
- Giới hạn mặc định: cách nhau 60 giây, tối đa 3 mã mỗi giờ.
- Đặt lại mật khẩu thành công sẽ đánh dấu email đã xác thực và thu hồi mọi phiên (hành vi hiện có).

### 5.6. UM-05: Gán/gỡ quyền admin

**`PATCH /api/admin/users/{id}/role`**

```json
{ "role": "ADMIN", "reason": "Thành viên đội nội dung" }
```

| Quy tắc | Mã lỗi |
|---|---|
| Không đổi role của chính mình | `CANNOT_MODIFY_SELF` |
| Cấp ADMIN yêu cầu email đã xác thực | `TARGET_EMAIL_NOT_VERIFIED` |
| Cấp ADMIN yêu cầu tài khoản đang hoạt động | `TARGET_ACCOUNT_DISABLED` |
| Role không đổi: trả 200, không ghi log | |

Sau khi đổi: thu hồi mọi phiên, đặt mốc thu hồi, ghi audit `ROLE_CHANGED` với `{"from":"USER","to":"ADMIN"}`.

### 5.7. Lịch sử thao tác

`GET /api/admin/audit-logs?targetId=&actorId=&action=&from=&to=&page=0&size=20`

Chỉ đọc. Không có API sửa hay xóa.

### 5.8. Mã lỗi mới trong `ErrorCode`

| Mã | HTTP |
|---|---|
| `USER_NOT_FOUND` | 404 |
| `SESSION_NOT_FOUND` | 404 |
| `CANNOT_MODIFY_SELF` | 409 |
| `LAST_ADMIN` | 409 |
| `TARGET_ACCOUNT_DISABLED` | 409 |
| `TARGET_EMAIL_NOT_VERIFIED` | 409 |

Dùng lại: `INVALID_TIME_RANGE`, `EMAIL_ALREADY_VERIFIED`, `PASSWORD_NOT_SET`, `TOO_MANY_REQUESTS`, `VALIDATION_ERROR`, `INVALID_PARAMETER`.

---

## 6. Bảo mật

### 6.1. Vá G1, G2

- Chặn tập trung trong `JwtTokenService`: `issue()` và `issueAccessToken()` ném `ACCOUNT_DISABLED` nếu user bị khóa.
- Với `changePassword`, lỗi này xảy ra trong transaction nên mật khẩu mới cũng được rollback.
- Viết test cho cả `verify-email` và `change-password`.

### 6.2. Vô hiệu access token (D2, D3)

**Mốc thu hồi**

- Key: `auth:revoked-before:{userId}`, value: epoch giây.
- TTL: bằng `app.jwt.access-expiration`.
- Thêm `OAuth2TokenValidator<Jwt>` vào bean `jwtDecoder`: từ chối nếu `iat <= mốc`. WebSocket dùng chung decoder nên được áp dụng luôn.
- `iat` chính xác đến giây: đăng nhập lại ngay trong cùng giây có thể bị từ chối một lần.
- Redis lỗi: cho qua và ghi cảnh báo, giống cách `AuthRateLimiter` đang làm. Route admin vẫn an toàn nhờ kiểm tra DB.

**Kiểm tra admin từ DB**

- Thêm `AuthorizationManager` thứ ba cho `/api/admin/**` và `/actuator/**`: user tồn tại, `role = ADMIN`, `status = ACTIVE`, email đã xác thực.
- Giữ nguyên 2 điều kiện hiện có.
- `/actuator/health/**` vẫn công khai như hiện tại.

### 6.3. Luôn còn ít nhất một admin

```sql
SELECT id FROM users
WHERE role = 'ADMIN' AND status = 'ACTIVE' AND email_verified
ORDER BY id
FOR UPDATE;
```

- Đổi status hoặc role: sau khi khóa, xác nhận người thao tác **vẫn nằm trong danh sách**, tránh trường hợp 2 admin gỡ quyền nhau cùng lúc.
- `UserServiceImpl.deleteAccount`: nếu là admin cuối cùng thì `LAST_ADMIN`.

### 6.4. Các việc khác

- **G4:** giới hạn `/api/auth/login` bằng `RateLimiter` sẵn có, khóa theo IP + hash email, dùng `max-login-attempts` / `lock-duration`. Cách này đếm mọi lần thử, kể cả lần thành công.
- **G5:** thêm biến `APP_CORS_ALLOWED_ORIGINS`; production chỉ cho phép domain admin.
- **G7:** gọi `deleteExpired` trong `SysMaintenanceJob`.
- Giới hạn tần suất cho thao tác ghi của admin trong `RateLimitFilter`, ví dụ 60 lần/phút.

---

## 7. Nhật ký thao tác (audit log)

| Action | Khi nào | Metadata |
|---|---|---|
| `USER_DISABLED` | Khóa | số phiên, số thiết bị bị thu hồi |
| `USER_ENABLED` | Mở khóa | |
| `SESSION_REVOKED` | Thu hồi 1 phiên | `familyId` |
| `ALL_SESSIONS_REVOKED` | Thu hồi tất cả | số phiên |
| `VERIFICATION_EMAIL_SENT` | Gửi lại mã xác thực | |
| `PASSWORD_RESET_SENT` | Gửi mã đặt lại | |
| `ROLE_CHANGED` | Đổi role | `from`, `to` |

Quy tắc:

- Ghi trong cùng transaction với thao tác, để không có thay đổi nào thiếu log.
- Không lưu email, mật khẩu, OTP, token.
- Lấy `request_id` từ MDC, IP từ `request.getRemoteAddr()`.

---

## 8. Cấu trúc mã nguồn

Đường dẫn gốc: `src/main/java/com/healthcare/kallo/`

**File mới**

```text
controller/admin/AdminUserController.java
controller/admin/AdminAuditLogController.java
service/admin/AdminUserQueryService.java       # danh sách, chi tiết, thiết bị, phiên
service/admin/AdminUserCommandService.java     # khóa, role, thu hồi, gửi email
service/admin/AdminAuditService.java
service/auth/TokenRevocationStore.java         # mốc thu hồi trên Redis
repository/admin/AdminAuditLogRepository.java
repository/auth/UserSpecifications.java
model/admin/AdminAuditLog.java
model/admin/enums/AdminAction.java
dto/request/admin/UpdateUserStatusRequest.java
dto/request/admin/UpdateUserRoleRequest.java
dto/response/admin/AdminUserListItem.java
dto/response/admin/AdminUserDetail.java
dto/response/admin/AdminDeviceResponse.java
dto/response/admin/AdminSessionResponse.java
dto/response/admin/AdminAuditLogResponse.java
security/auth/ActiveAdminAuthorizationManager.java
security/auth/RevokedTokenValidator.java
```

**File sửa**

| File | Nội dung |
|---|---|
| `config/SecurityConfig.java` | Authorization manager mới, validator cho decoder, CORS |
| `service/auth/impl/JwtTokenService.java` | Chặn DISABLED, ghi `deviceInfo` |
| `service/auth/impl/AuthServiceImpl.java` | Truyền thông tin thiết bị |
| `service/auth/PasswordResetService.java` | `requestResetByAdmin` |
| `service/auth/AuthRateLimiter.java`, `controller/auth/AuthController.java` | Giới hạn login |
| `service/auth/impl/UserServiceImpl.java` | Chặn xóa admin cuối |
| `service/sys/WebSocketSessionRegistry.java` | `closeAll(userId)` |
| `service/sys/SysMaintenanceJob.java` | Dọn refresh token |
| `service/sys/NotificationPushListener.java` | Bỏ qua user bị khóa |
| `repository/auth/UserRepository.java`, `RefreshTokenRepository.java` | Truy vấn mới |
| `model/auth/User.java` | `@DynamicUpdate` |
| `common/ErrorCode.java` | Mã lỗi mới |
| `filter/RateLimitFilter.java` | Giới hạn thao tác admin |

---

## 9. Giao diện Admin

| Màn hình | Thành phần chính |
|---|---|
| Đăng nhập | Dùng `/api/auth/login` hoặc `/google`; `user.role != ADMIN` thì từ chối |
| Danh sách người dùng | Ô tìm kiếm (debounce 300ms), bộ lọc, bảng, phân trang; lưu bộ lọc trên URL |
| Chi tiết người dùng | Tab: Thông tin · Thiết bị · Phiên đăng nhập · Lịch sử thao tác |
| Hộp thoại xác nhận | Cho khóa, đổi role, thu hồi tất cả; có ô lý do khi API yêu cầu |
| Lịch sử thao tác | Lọc theo người thực hiện, hành động, thời gian |

Quy tắc giao diện:

- Ẩn hoặc vô hiệu nút nguy hiểm trên chính tài khoản đang đăng nhập (backend vẫn phải chặn).
- Nút gửi email bị vô hiệu 60 giây sau khi bấm.
- Nhận 401 thì thử refresh một lần, thất bại thì về trang đăng nhập.
- Nhận 403 `FORBIDDEN` thì đăng xuất (có thể vừa bị gỡ quyền).

---

## 10. Các bước triển khai

Thời gian là ước lượng thô cho 1 lập trình viên đã quen code base.

### Giai đoạn 0: Vá bảo mật (1–1,5 ngày)

- [ ] Viết test tái hiện G1, G2
- [ ] Chặn DISABLED trong `JwtTokenService`
- [ ] Giới hạn login (G4)
- [ ] Dọn refresh token hết hạn (G7)

### Giai đoạn 1: Nền tảng (1,5–2 ngày)

- [ ] Migration `V3`
- [ ] Entity, repository, `AdminAuditService`
- [ ] `ActiveAdminAuthorizationManager`
- [ ] `TokenRevocationStore` và `RevokedTokenValidator`
- [ ] Mã lỗi mới, cấu hình CORS

### Giai đoạn 2: API đọc – UM-01, UM-02 (2 ngày)

- [ ] Specification, danh sách, lọc, phân trang
- [ ] Chi tiết, thiết bị, phiên
- [ ] Ghi `device_info`

### Giai đoạn 3: API thao tác – UM-03, 04, 05 (2–3 ngày)

- [ ] Khóa/mở khóa, đóng WebSocket, chặn push
- [ ] Thu hồi phiên
- [ ] Gửi mã xác thực và đặt lại mật khẩu
- [ ] Đổi role, bảo vệ admin cuối
- [ ] API audit log

### Giai đoạn 4: Giao diện (4–6 ngày)

- [ ] Khung admin, đăng nhập, quản lý token
- [ ] 4 màn hình ở mục 9
- [ ] Gửi `X-Device-Info` từ `kallo-frontend`

### Giai đoạn 5: Kiểm thử và phát hành (1–2 ngày)

- [ ] Hoàn thiện integration test
- [ ] Cập nhật Swagger và README
- [ ] Triển khai theo mục 12

**Tổng: khoảng 11,5–16,5 ngày công.** Mỗi giai đoạn nên là một pull request riêng.

---

## 11. Kiểm thử

Dùng JUnit 5 và Testcontainers PostgreSQL như `AuthFlowIntegrationTest`. Các test mốc thu hồi cần thêm Redis (container, hoặc fake của `TokenRevocationStore`).

| Nhóm | Trường hợp |
|---|---|
| Phân quyền | Không token → 401; USER → 403; ADMIN chưa xác thực email → 403; ADMIN hợp lệ → 200 |
| Phân quyền | Admin vừa bị gỡ quyền, dùng token cũ → bị từ chối ngay |
| Danh sách | Từng bộ lọc và kết hợp; `q` chứa `%`, `_`; biên ngày theo giờ Việt Nam; `size > 100`; `sort` không hợp lệ |
| Chi tiết | ID không tồn tại → 404; response không chứa hash, token, `googleSub` |
| Phiên | Nhiều lần refresh vẫn là 1 phiên; `familyId` của user khác → 404 |
| Khóa | Access token cũ → 401; refresh → 401; login → 403; WebSocket đóng; device token bị xóa |
| Khóa (G1, G2) | `verify-email` và `change-password` không cấp token cho user bị khóa |
| Khóa | Tự khóa → 409; khóa 2 lần chỉ có 1 log; thiếu lý do → 400 |
| Mở khóa | Đăng nhập lại được; phiên cũ không sống lại |
| Email | Đã xác thực → 409; gửi liên tiếp → 429; tài khoản Google → `PASSWORD_NOT_SET` |
| Role | Tự đổi → 409; chưa xác thực → 409; phiên cũ bị thu hồi |
| Đồng thời | 2 admin gỡ quyền nhau cùng lúc → còn ít nhất 1 admin |
| Xóa tài khoản | Admin cuối tự xóa → `LAST_ADMIN` |
| Audit | Mỗi thao tác thành công có đúng 1 log; thao tác lỗi không có log |

---

## 12. Triển khai và vận hành

### 12.1. Trình tự

1. Backup database.
2. Deploy backend (Flyway tự chạy `V3`).
3. Tạo admin đầu tiên.
4. Cấu hình `APP_CORS_ALLOWED_ORIGINS`.
5. Deploy admin web.
6. Thử khóa/mở khóa trên một tài khoản test.

### 12.2. Tạo admin đầu tiên

Đăng ký tài khoản bình thường, xác thực email, rồi chạy:

```sql
UPDATE users
SET role = 'ADMIN', updated_at = now()
WHERE lower(email) = lower('admin@your-domain.com')
  AND email_verified = TRUE
  AND status = 'ACTIVE';
-- Phải đúng 1 dòng được cập nhật
```

Đăng nhập lại để token nhận role mới.

### 12.3. Lưu ý vận hành

- `WebSocketSessionRegistry` lưu trong bộ nhớ. Nếu chạy nhiều instance, cần phát sự kiện đóng phiên qua Redis pub/sub.
- Rollback ứng dụng không cần xóa bảng mới; các index và bảng thêm vào không ảnh hưởng bản cũ.
- Nên quy định thời gian lưu audit log, ví dụ 12 tháng.

---

## 13. Tiêu chí hoàn thành

- [ ] 11 endpoint ở mục 5.1 hoạt động và có trên Swagger
- [ ] Người bị khóa mất quyền truy cập ngay và không lấy được token mới bằng bất kỳ endpoint nào
- [ ] Gỡ quyền admin có hiệu lực ngay
- [ ] Mọi thao tác ghi của admin đều có audit log
- [ ] Không response nào lộ hash, token, OTP
- [ ] `./gradlew build` xanh
- [ ] Giao diện thực hiện được toàn bộ UM-01 đến UM-05

---

## 14. Điểm cần bạn chốt

Kế hoạch đang dùng phương án mặc định bên dưới.

| # | Câu hỏi | Mặc định |
|---|---|---|
| 1 | Admin web đặt ở đâu, công nghệ gì? | Repo riêng, React + TypeScript |
| 2 | Có cần khóa tạm thời (tự mở sau N ngày)? | Không, vì cần thêm cột và job |
| 3 | Có gửi email báo người dùng khi bị khóa? | Không |
| 4 | Có cần lưu `last_login_at`? | Không, dùng `lastTokenIssuedAt` |
| 5 | Có cần 2FA cho admin? | Chưa, nên làm ở giai đoạn sau |
| 6 | Tìm tên không dấu ("nguyen" ra "Nguyễn")? | Chưa; nếu cần thì thêm cột `display_name_unaccented` |
