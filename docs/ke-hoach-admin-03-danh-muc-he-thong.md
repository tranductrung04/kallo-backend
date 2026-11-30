# Kế hoạch triển khai Admin Panel – 03. Danh mục hệ thống (System Catalogs)

> Repo: `tranductrung04/kallo-backend` · nhánh `feat/admin` · đối chiếu tại commit `a3a528b` · ngày lập: 30/11/2026
> Phụ thuộc kế hoạch 01: bảng `admin_audit_logs` (migration `V3`), `AdminAuditService`, `ActiveAdminAuthorizationManager`.
> Phụ thuộc kế hoạch 02: cơ chế khóa lạc quan `version` và mã lỗi `VERSION_CONFLICT` (xác nhận lại trong `ErrorCode` trước khi dùng).
>
> **Cách lập tài liệu:** đọc code và SQL trong repo. Số liệu seed ở mục 2.1 được đếm bằng cách phân tích file `V2__data.sql`, **chưa chạy migration** trên PostgreSQL và **chưa chạy build/test**. Các chỗ chưa kiểm chứng được ghi rõ là "cần xác nhận".

## Mục lục

1. [Phạm vi](#1-phạm-vi)
2. [Hiện trạng](#2-hiện-trạng)
3. [Quyết định thiết kế](#3-quyết-định-thiết-kế)
4. [Cơ sở dữ liệu](#4-cơ-sở-dữ-liệu)
5. [Đặc tả API](#5-đặc-tả-api)
6. [Quy tắc nghiệp vụ và an toàn dữ liệu](#6-quy-tắc-nghiệp-vụ-và-an-toàn-dữ-liệu)
7. [Cấu trúc mã nguồn](#7-cấu-trúc-mã-nguồn)
8. [Giao diện](#8-giao-diện)
9. [Các bước triển khai](#9-các-bước-triển-khai)
10. [Kiểm thử](#10-kiểm-thử)
11. [Triển khai](#11-triển-khai)
12. [Tiêu chí hoàn thành](#12-tiêu-chí-hoàn-thành)
13. [Điểm cần bạn chốt](#13-điểm-cần-bạn-chốt)

---

## 1. Phạm vi

| Mã | Chức năng | Use case (cho biểu đồ) |
|---|---|---|
| CT-01 | Loại vận động và hệ số MET | View Activity Types, Add Activity Type, Update Activity Type and MET, Activate/Deactivate Activity Type, Preview Calories |
| CT-02 | Bệnh mãn tính | View Chronic Conditions, Add Chronic Condition, Update Chronic Condition, Activate/Deactivate Chronic Condition, View Usage Count |

Mức ưu tiên: cả hai đều 🟡 (trung bình). Tuy vậy **CT-02 có một rủi ro an toàn** (lỗi C1 ở mục 2.3) cần vá trước khi cho admin tắt bệnh.

**Ngoài phạm vi:**

- Xóa cứng loại vận động hoặc bệnh mãn tính.
- Tính lại calo cho lịch sử hoạt động sau khi đổi MET.
- Bảng quy tắc dinh dưỡng theo bệnh dạng dữ liệu (hiện các quy tắc nằm trong code Java, xem 2.2). Đây là việc của một kế hoạch riêng, xem mục 13 câu 6.
- Cấu hình `app.act.*` (`ActProperties`: MET đi bộ khi tính calo từ số bước, tốc độ, độ dài sải chân).
- Xem danh sách người dùng đang mắc một bệnh cụ thể (dữ liệu sức khỏe nhạy cảm, chỉ xem số lượng).

---

## 2. Hiện trạng

### 2.1. Dữ liệu seed

Đếm từ `V2__data.sql`:

| Chỉ số | Giá trị |
|---|---|
| Loại vận động (`activity_types`) | 82 (12 loại gốc + 70 loại "đồng bộ từ frontend", chú thích trong seed ghi "MET pending final Compendium verification") |
| Phân bố nhóm (`category`) | `SPORT` 47, `GYM` 8, `MIND_BODY` 7, `RUNNING` 4, `SWIMMING` 4, `CARDIO` 4, `OTHER` 4, `WALKING` 2, `CYCLING` 2 |
| Khoảng `met_moderate` | 1,5 (`MEDITATION`) đến 11,8 (`JUMP_ROPE`) |
| Loại có `met_light` hoặc `met_vigorous` | **0 / 82** (chỉ có `met_moderate`) |
| Loại có `has_distance = TRUE` | 18 |
| `sort_order` | 1–12 và 20–89, không trùng |
| `name_vi` trùng nhau | 1 cặp: "Bóng vợt" (`RACQUETBALL` và `LACROSSE`) |
| Bệnh mãn tính (`chronic_conditions`) | 5, đều `is_active = true`, id cố định dạng `20000000-0000-0000-0000-00000000000x` |
| Mã bệnh | `DIABETES_T2`, `DIABETES_T1`, `HYPERTENSION`, `GOUT`, `CHRONIC_KIDNEY_DISEASE` |

### 2.2. Cách hệ thống đang dùng hai danh mục này

Đây là các ràng buộc mà admin panel phải tôn trọng.

**Loại vận động**

| Nơi dùng | Hành vi | Hệ quả cho admin |
|---|---|---|
| `GET /api/activity-types` (`ActivityTypeServiceImpl`) | Chỉ trả loại `active = true`, sắp theo `sort_order`, `code` | Tắt một loại là ẩn khỏi app |
| `ActivityLogServiceImpl.activeType()` | Tạo và **sửa** log đều yêu cầu loại còn `active`, nếu không trả `ACTIVITY_TYPE_UNKNOWN` | Tắt loại làm người dùng không sửa được log cũ của loại đó (lỗi C4) |
| `ActivityLogServiceImpl.met()` | Chọn cột MET theo cường độ `LIGHT/MODERATE/VIGOROUS`; giá trị `NULL` thì trả `VALIDATION_ERROR` ("Selected intensity is not supported") | Hiện 82/82 loại chỉ dùng được cường độ `MODERATE` (lỗi C3) |
| `CalorieCalculator` | `MET × kg × phút / 60`, làm tròn 1 chữ số (HALF_UP) | Dùng cùng công thức cho phần xem trước ở giao diện admin |
| `activity_logs.met` | Lưu **bản chụp** MET lúc ghi | Đổi MET danh mục không đổi lịch sử. Nhưng khi người dùng **sửa** log cũ, `update()` tính lại bằng MET hiện hành |
| `ActivityDailyAggregatorImpl.stepCalories` | Log thuộc nhóm `WALKING` hoặc `RUNNING` được coi là đã "phủ" khoảng thời gian của bước chân để không cộng trùng calo | `category` có ý nghĩa nghiệp vụ, không chỉ là nhãn hiển thị |
| `ActivityLogServiceImpl.normalizeCode()` | Bảng alias cứng: 25 alias (`walking`, `d_cycling`, `b_soccer`, `y_yoga`, ...) trỏ về 16 mã đích. Alias lạ thì bỏ tiền tố một chữ cái và viết hoa | 16 mã đích là mã "lõi" mà app cũ phụ thuộc. Đổi mã hoặc tắt chúng làm các alias hỏng |
| `validateDistance()` | Chỉ nhận `distanceKm` khi `has_distance = TRUE` | Đổi `has_distance` thành `FALSE` làm log mới có quãng đường bị 400 |
| `ActivityResponse` | Trả `activityType`, `nameVi`, `category` lấy từ DB | Lịch sử vẫn hiển thị loại đã tắt; app phải chịu được loại không còn trong danh sách |

16 mã đích của alias: `WALK_BRISK`, `RUN_8KMH`, `CYCLING_MODERATE`, `SWIM_GENERAL`, `WEIGHT_TRAINING`, `YOGA_HATHA`, `BADMINTON`, `PICKLEBALL`, `SOCCER`, `JUMP_ROPE`, `GENERAL_WORKOUT`, `HIKING`, `BASKETBALL`, `TABLE_TENNIS`, `RUNNING_FAST`, `JOGGING`.

**Bệnh mãn tính**

| Nơi dùng | Hành vi | Hệ quả cho admin |
|---|---|---|
| `GET /api/v1/chronic-conditions` | Chỉ trả bệnh `is_active = true`, sắp theo tên | Tắt bệnh là ẩn khỏi danh sách chọn |
| `GET/PUT /api/v1/users/me/chronic-conditions` | GET trả mọi bệnh người dùng đang có, **không lọc** `is_active`. PUT thay toàn bộ tập bệnh | Người dùng vẫn thấy bệnh đã tắt trong hồ sơ của mình |
| `VectorSimilarityEngine`, `RuleBasedMenuGenerator` | **Mã bệnh được hard-code**: `DIABETES`, `DIABETES_T1`, `DIABETES_T2` (loại món > 10 g đường/khẩu phần, tổng đường ≤ 25 g/ngày), `HYPERTENSION`, `GOUT`, `CHRONIC_KIDNEY_DISEASE` (chỉ giảm ưu tiên món chiên rán, hải sản, thịt đỏ, đạm cao theo lời giải thích trong code) | Admin **thêm** bệnh mới chỉ lưu hồ sơ, **không** ảnh hưởng thực đơn vì chưa có quy tắc cho mã đó |
| `MealPlanServiceImpl.loadConditionCodes()` | Chỉ lấy bệnh còn `isActive` | Tắt bệnh làm mất ràng buộc thực đơn của người đã mắc (lỗi C1) |
| `HealthChatContextProvider.resolveChronicConditions()` | Chỉ lấy bệnh còn `isActive`, đưa `code` và `name` (không có `description`) vào ngữ cảnh chat AI | Cùng lỗi C1. `name` do admin nhập đi vào prompt nên phải chặn xuống dòng và ký tự điều khiển |
| `user_chronic_conditions.condition_id` | FK không `ON DELETE` | Xóa cứng bị DB chặn, phù hợp quyết định chỉ ẩn |

### 2.3. Lỗi và thiếu sót phát hiện khi đọc code

| # | Mức | Vấn đề | Hướng xử lý |
|---|---|---|---|
| C1 | **Cao** | `loadConditionCodes()` và `resolveChronicConditions()` lọc `isActive`. Khi admin tắt một bệnh, người đã mắc không còn bị lọc đường hay giảm ưu tiên món trong thực đơn, và AI chat không còn biết bệnh đó | Bỏ lọc `isActive` ở hai chỗ đọc này. `is_active` chỉ để ẩn khỏi danh sách chọn. **Phải xong trước khi mở API tắt bệnh** |
| C2 | Cao | `updateUserChronicConditions` kiểm tra id tồn tại nhưng **không kiểm tra `is_active`**, nên người dùng gán được bệnh đã ẩn. Danh sách có `conditionId` trùng làm `saveAllAndFlush` ghi trùng khóa chính (cần test tái hiện, có thể ra 500) | Chặn **thêm mới** bệnh đã tắt, nhưng vẫn cho giữ bệnh đã tắt mà người dùng đang có (app gửi lại cả tập). Loại trùng hoặc trả `VALIDATION_ERROR` |
| C3 | Trung bình | 82/82 loại thiếu `met_light` và `met_vigorous`, nên chọn cường độ nhẹ/mạnh luôn lỗi. `ActivityTypeResponse` trả `null`, cần xác nhận mobile ẩn các lựa chọn này | Admin được điền MET nhẹ/mạnh. Thống nhất với mobile: chỉ hiện cường độ có MET khác `null` |
| C4 | Trung bình | `update()` gọi `activeType(request.activityType())` kể cả khi loại không đổi. Loại đã tắt thì sửa ghi chú hay thời lượng của log cũ cũng bị `ACTIVITY_TYPE_UNKNOWN` | Nếu `activityType` trong request trùng loại hiện có của log thì không yêu cầu `active` |
| C5 | Trung bình | `category` là `VARCHAR(20)` tự do, không `CHECK`, nhưng code so sánh chuỗi `"WALKING"`, `"RUNNING"` | Thêm `CHECK` theo 9 giá trị hiện có, DTO dùng enum |
| C6 | Trung bình | `met_light` và `met_vigorous` không có `CHECK` miền giá trị và thứ tự. Chỉ `met_moderate` có `0 < MET ≤ 25` | Thêm `CHECK` ở `V5` |
| C7 | Thấp | `name_vi` trùng ("Bóng vợt"), không có ràng buộc duy nhất. `chronic_conditions.name` cũng không duy nhất | Đổi tên một trong hai và thêm unique index không phân biệt hoa thường |
| C8 | Thấp | Nhiều loại ít phù hợp thị trường Việt Nam (`SNOWSHOEING`, `SHOVELING_SNOW`, `SNOWMOBILING`, `CROSS_COUNTRY_SKIING`, `DOWNHILL_SKIING`, `CURLING`, `HUNTING`, ...) | Cho admin ẩn; việc có ẩn hàng loạt hay không là quyết định nghiệp vụ (mục 13) |
| C9 | Thấp | `admin_audit_logs.target_id` là `UUID NOT NULL`, nhưng khóa của `activity_types` là chuỗi `code` | Thêm cột `target_key` (mục 4) |

---

## 3. Quyết định thiết kế

| # | Quyết định | Lý do |
|---|---|---|
| D1 | **Không xóa cứng.** Chỉ ẩn bằng `active` / `is_active` | `activity_logs.activity_type` và `user_chronic_conditions.condition_id` tham chiếu tới hai bảng này |
| D2 | `code` **bất biến** sau khi tạo, định dạng `UPPER_SNAKE` | Code Java hard-code mã bệnh, mã vận động và bảng alias |
| D3 | 16 mã đích của alias là **mã lõi**: không được tắt, vẫn sửa được MET | Tắt làm các alias của app cũ trả `ACTIVITY_TYPE_UNKNOWN` |
| D4 | Đổi MET chỉ áp dụng cho log mới (và log được người dùng sửa). **Không tính lại lịch sử** | `activity_logs.met` là bản chụp; tính lại lịch sử cần kế hoạch riêng |
| D5 | Đổi MET > 30% so với giá trị cũ phải gửi `confirmLargeChange = true` | Chặn lỗi gõ nhầm (ví dụ 8,3 thành 83 hoặc 0,83) |
| D6 | `category` chỉ chọn trong 9 giá trị. **Chặn đổi từ/đến `WALKING`, `RUNNING`** | Nhóm này quyết định cách tính calo bước chân (mục 2.2) |
| D7 | Khóa lạc quan bằng cột `version` (giống `foods` ở `V4`), lỗi `VERSION_CONFLICT` | Hai admin sửa cùng một dòng |
| D8 | Bệnh mãn tính: **tách "dữ liệu" khỏi "quy tắc"**. Response admin có cờ chỉ đọc `hasMenuRules` và `menuRuleEffect` | Bệnh mới không có quy tắc thực đơn; admin cần biết để không hiểu nhầm |
| D9 | Tắt bệnh **chỉ ẩn khỏi danh sách chọn**, quy tắc vẫn áp dụng cho người đã mắc (sau khi vá C1) | An toàn cho người dùng đã khai bệnh |
| D10 | Admin chỉ thấy **số lượng** người dùng mỗi bệnh, không thấy danh sách | Dữ liệu sức khỏe nhạy cảm |
| D11 | Mọi thay đổi ghi `admin_audit_logs` với trạng thái trước và sau; `reason` (5–500 ký tự) bắt buộc khi đổi MET, `has_distance` hoặc trạng thái | Cùng chuẩn kế hoạch 01 |
| D12 | Tách bảng alias ra `ActivityCodeAliases` dùng chung cho `normalizeCode()` và chính sách "mã lõi" | Một nguồn sự thật, tránh danh sách lõi lệch với alias |
| D13 | Không đổi hình dạng `ActivityTypeResponse` và `ChronicConditionResponseDto` | Giữ tương thích app mobile hiện có |

---

## 4. Cơ sở dữ liệu

Migration mới: `V5__admin_catalog_management.sql` (hiện đã có `V1`–`V4`). Chỉ thêm cột và ràng buộc, không xóa gì.

```sql
-- ========== Dọn dữ liệu trước khi thêm ràng buộc ==========
-- Tên đề xuất, chờ chốt ở mục 13 câu 7
UPDATE activity_types SET name_vi = 'Bóng vợt Lacrosse'    WHERE code = 'LACROSSE';
UPDATE activity_types SET name_vi = 'Bóng vợt Racquetball' WHERE code = 'RACQUETBALL';

-- ========== CT-01: activity_types ==========
ALTER TABLE activity_types
    ADD COLUMN version    INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD CONSTRAINT chk_activity_types_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    ADD CONSTRAINT chk_activity_types_category
        CHECK (category IN ('WALKING', 'RUNNING', 'CYCLING', 'SWIMMING',
                            'MIND_BODY', 'SPORT', 'GYM', 'CARDIO', 'OTHER')),
    ADD CONSTRAINT chk_activity_types_met_range
        CHECK ((met_light    IS NULL OR (met_light    > 0 AND met_light    <= 25))
           AND (met_vigorous IS NULL OR (met_vigorous > 0 AND met_vigorous <= 25))),
    ADD CONSTRAINT chk_activity_types_met_order
        CHECK ((met_light    IS NULL OR met_light    <= met_moderate)
           AND (met_vigorous IS NULL OR met_vigorous >= met_moderate));

CREATE UNIQUE INDEX uq_activity_types_name_vi ON activity_types (lower(name_vi));

-- ========== CT-02: chronic_conditions ==========
ALTER TABLE chronic_conditions
    ADD COLUMN version    INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD CONSTRAINT chk_chronic_conditions_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,49}$');

CREATE UNIQUE INDEX uq_chronic_conditions_name ON chronic_conditions (lower(name));

-- ========== Audit: đích có khóa chuỗi ==========
ALTER TABLE admin_audit_logs ADD COLUMN target_key VARCHAR(100);

CREATE INDEX idx_admin_audit_target_key
    ON admin_audit_logs (target_type, target_key, created_at DESC)
    WHERE target_key IS NOT NULL;

-- Nhân tiện (xem review module 01): truy vấn audit lọc theo target_id không có target_type
CREATE INDEX idx_admin_audit_target_id ON admin_audit_logs (target_id, created_at DESC);
```

**Ghi chú**

- Toàn bộ seed hiện tại thỏa các `CHECK` ở trên (mã đều viết hoa, dài tối đa 20 ký tự; 9 nhóm khớp; MET trong 1,5–11,8). Bản chạy thật trên DB đã có dữ liệu do admin nhập tay có thể không thỏa, nên chạy các truy vấn kiểm tra ở mục 11 trước.
- `activity_types.code` là chuỗi, nên với audit: `target_type = 'ACTIVITY_TYPE'`, `target_key = code`, `target_id` = UUID xác định từ `UUID.nameUUIDFromBytes(("activity_type:" + code).getBytes(UTF_8))` để thỏa `NOT NULL`. Với bệnh mãn tính: `target_type = 'CHRONIC_CONDITION'`, `target_id` = `chronic_conditions.id`.
- **Đếm lượt dùng loại vận động:** `activity_logs` chưa có index theo `activity_type`, nên truy vấn đếm sẽ quét toàn bảng. Đề xuất (mục 13 câu 8):
  ```sql
  CREATE INDEX idx_activity_logs_type ON activity_logs (activity_type) WHERE deleted_at IS NULL;
  ```
  Bảng này ghi nhiều, nên nếu lớn hãy tách thành migration riêng chạy ngoài transaction (`CREATE INDEX CONCURRENTLY`, cấu hình Flyway `executeInTransaction=false`). Danh sách chỉ đếm khi có `includeUsage=true`.
- Entity cần thêm `@Version Integer version` và `Instant updatedAt` cho `ActivityType` và `ChronicCondition`. Cấu hình `ddl-auto: validate` sẽ báo lỗi nếu lệch cột.
- `ChronicCondition.isActive` đang là field `boolean isActive` (Lombok sinh `isActive()`); giữ nguyên để không phải sửa nơi gọi.

---

## 5. Đặc tả API

Tiền tố `/api/admin/**` đã được `SecurityConfig` bảo vệ bằng `ADMIN` + email đã xác minh + `ActiveAdminAuthorizationManager` (kiểm tra DB), và `RateLimitFilter` áp dụng bucket `admin-write` cho thao tác ghi. Không cần sửa cấu hình bảo mật.

Dùng chung `PageResponse`, `AdminReasonRequest` (trường `reason`) và mẫu phân trang của module 01 (`page` từ 0, `size` tối đa 100 theo quy ước hiện có; riêng danh mục này đặt mặc định 100 vì chỉ ~82 dòng).

### 5.1. CT-01: Loại vận động và MET

| Method | Endpoint |
|---|---|
| GET | `/api/admin/activity-types?q=&category=&active=&includeUsage=&sort=&page=&size=` |
| GET | `/api/admin/activity-types/{code}` (kèm lượt dùng, danh sách alias, cờ `core`) |
| POST | `/api/admin/activity-types` |
| PUT | `/api/admin/activity-types/{code}` |
| POST | `/api/admin/activity-types/{code}/deactivate` |
| POST | `/api/admin/activity-types/{code}/activate` |

- `q`: tìm trong `code` và `name_vi`, không phân biệt hoa thường, có escape ký tự `LIKE` như module 01.
- `active`: `true`, `false` hoặc bỏ trống (tất cả).
- `sort`: `sortOrder` (mặc định), `code`, `nameVi`, `category`, `metModerate`. Dùng whitelist, thêm `code` làm khóa phụ để thứ tự ổn định.
- Không có `DELETE`.

**Tạo mới**

```json
{
  "code": "PADEL",
  "nameVi": "Padel",
  "category": "SPORT",
  "metLight": null,
  "metModerate": 6.0,
  "metVigorous": null,
  "hasDistance": false,
  "sortOrder": 90
}
```

(Giá trị minh họa, không phải số liệu đề xuất.)

**Cập nhật** (`code` lấy từ đường dẫn, không sửa được)

```json
{
  "version": 2,
  "nameVi": "Chạy bộ 8 km/h",
  "category": "RUNNING",
  "metLight": 6.0,
  "metModerate": 8.3,
  "metVigorous": 10.0,
  "hasDistance": true,
  "sortOrder": 2,
  "confirmLargeChange": false,
  "reason": "Bổ sung MET nhẹ và mạnh theo Compendium"
}
```

**Response (một dòng danh sách)**

```json
{
  "code": "RUN_8KMH",
  "nameVi": "Chạy bộ 8 km/h",
  "category": "RUNNING",
  "metLight": null,
  "metModerate": 8.3,
  "metVigorous": null,
  "hasDistance": true,
  "sortOrder": 2,
  "active": true,
  "core": true,
  "usageCount": 1240,
  "version": 0,
  "updatedAt": "2026-11-30T03:00:00Z"
}
```

`usageCount` chỉ có khi `includeUsage=true`. Bản chi tiết thêm `distinctUsers`, `aliases` (ví dụ `["running", "c_running"]` lấy từ `ActivityCodeAliases`) và `lastUsedAt`.

**Quy tắc kiểm tra dữ liệu**

| Trường | Quy tắc |
|---|---|
| `code` | Chỉ khi tạo. `^[A-Z][A-Z0-9_]{1,39}$`, duy nhất, không trùng alias đang có |
| `nameVi` | 2–100 ký tự sau khi trim, không xuống dòng, duy nhất không phân biệt hoa thường |
| `category` | Một trong 9 giá trị (enum `ActivityCategory`) |
| `metModerate` | Bắt buộc, 1 chữ số thập phân, `0 < MET ≤ 25` |
| `metLight`, `metVigorous` | `null` hoặc `0 < MET ≤ 25`; `metLight ≤ metModerate ≤ metVigorous` |
| `sortOrder` | 0–9999; khi tạo mà bỏ trống thì lấy `max(sort_order) + 1` |
| `version` | Bắt buộc khi sửa, sai thì `VERSION_CONFLICT` |
| `reason` | 5–500 ký tự, bắt buộc khi thay đổi bất kỳ MET, `hasDistance` hoặc trạng thái |
| `confirmLargeChange` | Phải là `true` nếu bất kỳ MET nào đã có giá trị cũ mà đổi hơn 30% |

**Quy tắc đổi trạng thái và nhóm**

- `deactivate` một mã lõi: `409 ACTIVITY_TYPE_PROTECTED`.
- Đổi `category` từ hoặc sang `WALKING`/`RUNNING`: `409 CATEGORY_CHANGE_NOT_ALLOWED` (muốn đổi phải qua migration).
- Đổi MET quá ngưỡng mà thiếu `confirmLargeChange`: `422 MET_CHANGE_NEEDS_CONFIRMATION`, kèm giá trị cũ và mới trong chi tiết lỗi.
- Gọi `activate`/`deactivate` khi trạng thái đã đúng: trả 200 không đổi gì, không ghi audit.

### 5.2. CT-02: Bệnh mãn tính

| Method | Endpoint |
|---|---|
| GET | `/api/admin/chronic-conditions?q=&active=&includeUsage=&page=&size=` |
| GET | `/api/admin/chronic-conditions/{id}` (kèm `userCount`, thông tin quy tắc thực đơn) |
| POST | `/api/admin/chronic-conditions` |
| PUT | `/api/admin/chronic-conditions/{id}` |
| POST | `/api/admin/chronic-conditions/{id}/deactivate` |
| POST | `/api/admin/chronic-conditions/{id}/activate` |

**Tạo mới**

```json
{
  "code": "HYPERLIPIDEMIA",
  "name": "Rối loạn mỡ máu",
  "description": "Mô tả ngắn hiển thị cho người dùng"
}
```

**Cập nhật** (`code` không sửa được)

```json
{
  "version": 0,
  "name": "Tăng huyết áp",
  "description": "Huyết áp cao - khuyến nghị hạn chế natri và chất béo bão hòa",
  "reason": "Chỉnh lại mô tả"
}
```

**Response**

```json
{
  "id": "20000000-0000-0000-0000-000000000003",
  "code": "HYPERTENSION",
  "name": "Tăng huyết áp",
  "description": "Huyết áp cao - khuyến nghị hạn chế natri và chất béo bão hòa",
  "active": true,
  "hasMenuRules": true,
  "menuRuleEffect": "SOFT_PENALTY",
  "userCount": 42,
  "version": 0,
  "createdAt": "2026-01-01T00:00:00Z",
  "updatedAt": "2026-01-01T00:00:00Z"
}
```

- `hasMenuRules` và `menuRuleEffect` (`HARD_FILTER`, `SOFT_PENALTY`, `NONE`) lấy từ `ChronicConditionRules`, **chỉ đọc**. Theo code hiện tại: nhóm `DIABETES*` là `HARD_FILTER`; `HYPERTENSION`, `GOUT`, `CHRONIC_KIDNEY_DISEASE` là `SOFT_PENALTY`; mã khác là `NONE`.
- `userCount` là số lượng tổng hợp, **không** trả danh sách người dùng.
- `deactivate` trả thêm `affectedUsers` để giao diện hiển thị cảnh báo.

**Quy tắc kiểm tra dữ liệu**

| Trường | Quy tắc |
|---|---|
| `code` | Chỉ khi tạo. `^[A-Z][A-Z0-9_]{1,49}$`, duy nhất |
| `name` | 2–150 ký tự, trim, **không xuống dòng và không ký tự điều khiển** (tên đi vào prompt chat AI), duy nhất không phân biệt hoa thường |
| `description` | Tối đa 1000 ký tự, văn bản thuần. Hiển thị cho người dùng, **không** đưa vào prompt chat |
| `version`, `reason` | Như 5.1. `reason` bắt buộc khi sửa `name`, `description` hoặc đổi trạng thái |

### 5.3. Mã lỗi mới

| Mã | HTTP |
|---|---|
| `ACTIVITY_TYPE_NOT_FOUND`, `CHRONIC_CONDITION_NOT_FOUND` | 404 |
| `ACTIVITY_TYPE_CODE_EXISTS`, `CHRONIC_CONDITION_CODE_EXISTS`, `CATALOG_NAME_EXISTS` | 409 |
| `ACTIVITY_TYPE_PROTECTED`, `CATEGORY_CHANGE_NOT_ALLOWED` | 409 |
| `MET_CHANGE_NEEDS_CONFIRMATION` | 422 |
| `VERSION_CONFLICT` (dùng lại từ kế hoạch 02) | 409 |

Các lỗi sai miền giá trị và thứ tự MET dùng `VALIDATION_ERROR` hiện có kèm `field` và `message`, theo cách `ActivityLogServiceImpl` đang làm.

`GlobalExceptionHandler` cần ánh xạ thêm vi phạm `uq_activity_types_name_vi`, `uq_chronic_conditions_name`, khóa chính `activity_types` và lỗi khóa lạc quan, nếu chưa được ánh xạ từ kế hoạch 02. Nếu không, các trường hợp này sẽ ra 500.

---

## 6. Quy tắc nghiệp vụ và an toàn dữ liệu

### 6.1. Bệnh mãn tính (ưu tiên cao nhất)

1. **Vá C1 trước.** Chỉ cho phép endpoint `deactivate` hoạt động trên môi trường thật sau khi `loadConditionCodes()` và `resolveChronicConditions()` ngừng lọc `isActive`. Có test hồi quy (mục 10).
2. `is_active = false` nghĩa là "không cho chọn thêm", không phải "ngừng áp dụng quy tắc".
3. Thêm bệnh mới **không** tạo quy tắc thực đơn. Giao diện phải hiển thị cảnh báo khi `hasMenuRules = false` (mục 8).
4. `description` và `name` là nội dung y khoa hiển thị cho người dùng. Chỉ nên có lời khuyên chung về chế độ ăn, không chỉ định điều trị. Nên có người có chuyên môn duyệt (mục 13 câu 9).
5. Chỉ trả `userCount`. Không có endpoint nào liệt kê người dùng theo bệnh.
6. Dữ liệu `user_chronic_conditions` không bị admin sửa trong module này.

### 6.2. Loại vận động và MET

| Thay đổi | Ảnh hưởng | Biện pháp |
|---|---|---|
| Đổi MET | Log mới và log được người dùng sửa dùng MET mới; lịch sử giữ nguyên | Cảnh báo ở UI, `confirmLargeChange`, audit ghi MET cũ và mới |
| Điền `metLight`/`metVigorous` (từ `NULL`) | App có thể bắt đầu cho chọn cường độ nhẹ/mạnh | Thống nhất với mobile (C3) |
| Đặt `metLight`/`metVigorous` về `NULL` | Log mới chọn cường độ đó bị 400 | Cảnh báo, bắt buộc `reason` |
| `active = false` | Ẩn khỏi danh sách; log mới bị chặn; (sau vá C4) log cũ vẫn sửa được | Chặn với mã lõi |
| Đổi `category` | Có thể đổi cách tính calo bước chân nếu liên quan `WALKING`/`RUNNING` | Chặn đổi từ/đến hai nhóm này |
| `hasDistance` true thành false | Log mới có `distanceKm` bị 400 | Cảnh báo, bắt buộc `reason` |

Thêm `ActivityTypePolicy` (hoặc phương thức trong `AdminActivityTypeService`) gom các quy tắc trên để test riêng.

### 6.3. Audit

| Action | `target_type` | Metadata |
|---|---|---|
| `ACTIVITY_TYPE_CREATED` | `ACTIVITY_TYPE` | Toàn bộ giá trị ban đầu |
| `ACTIVITY_TYPE_UPDATED` | `ACTIVITY_TYPE` | Các trường đổi (trước/sau), `reason` |
| `ACTIVITY_TYPE_STATUS_CHANGED` | `ACTIVITY_TYPE` | `active` trước/sau, `reason` |
| `CHRONIC_CONDITION_CREATED` | `CHRONIC_CONDITION` | Giá trị ban đầu |
| `CHRONIC_CONDITION_UPDATED` | `CHRONIC_CONDITION` | `name`/`description` trước/sau, `reason` |
| `CHRONIC_CONDITION_STATUS_CHANGED` | `CHRONIC_CONDITION` | `active` trước/sau, `affectedUsers`, `reason` |

- Thêm 6 giá trị vào enum `AdminAction`.
- Mở rộng `AdminAuditService.record(...)` để nhận `targetKey` và `AdminAuditLogController` có tham số lọc `targetKey`.
- Ghi audit trong cùng transaction với thay đổi, như module 01.
- Không ghi audit khi yêu cầu không làm đổi dữ liệu.

### 6.4. Vá API người dùng

| # | Việc | Nơi sửa |
|---|---|---|
| C1 | Bỏ lọc `isActive` khi nạp mã bệnh để áp quy tắc | `MealPlanServiceImpl.loadConditionCodes`, `HealthChatContextProvider.resolveChronicConditions` |
| C2 | Chặn thêm bệnh đã tắt (cho giữ bệnh đã có), xử lý `conditionId` trùng | `ChronicConditionServiceImpl.updateUserChronicConditions` |
| C4 | Bỏ yêu cầu `active` khi `activityType` không đổi lúc sửa log | `ActivityLogServiceImpl.update` |
| D12 | Tách bảng alias ra `ActivityCodeAliases` | `ActivityLogServiceImpl.normalizeCode` |
| Mới | Gom hằng số mã bệnh vào `ChronicConditionRules`, để `VectorSimilarityEngine` và `RuleBasedMenuGenerator` dùng thay cho chuỗi lặp | Hai class engine |

### 6.5. Đồng thời và bộ nhớ đệm

- Hai admin sửa cùng một dòng: người lưu sau nhận `VERSION_CONFLICT` và giao diện tải lại dữ liệu.
- Không có cache phía server cho hai danh mục này. App mobile gọi trực tiếp các endpoint công khai, nên thay đổi có hiệu lực ngay sau commit (không tính cache phía client; mục 13 câu 10).

---

## 7. Cấu trúc mã nguồn

```
src/main/java/com/healthcare/kallo/
├── controller/admin/
│   ├── AdminActivityTypeController.java          (mới)
│   └── AdminChronicConditionController.java      (mới)
├── service/admin/
│   ├── AdminActivityTypeService.java             (mới: CRUD, chính sách, audit)
│   └── AdminChronicConditionService.java         (mới)
├── service/act/
│   └── ActivityCodeAliases.java                  (mới: tách từ normalizeCode)
├── service/profile/
│   └── ChronicConditionRules.java                (mới: mã bệnh có quy tắc, mức tác động)
├── dto/request/admin/
│   ├── CreateActivityTypeRequest.java            (mới)
│   ├── UpdateActivityTypeRequest.java            (mới)
│   ├── CreateChronicConditionRequest.java        (mới)
│   └── UpdateChronicConditionRequest.java        (mới)
├── dto/response/admin/
│   ├── AdminActivityTypeItem.java                (mới)
│   ├── AdminActivityTypeDetail.java              (mới)
│   ├── AdminChronicConditionItem.java            (mới)
│   └── AdminChronicConditionDetail.java          (mới)
├── model/act/ActivityType.java                   (sửa: version, updatedAt)
├── model/act/enums/ActivityCategory.java         (mới: 9 nhóm, dùng ở DTO)
├── model/profile/ChronicCondition.java           (sửa: version, updatedAt)
├── model/admin/enums/AdminAction.java            (sửa: +6 giá trị)
├── repository/act/ActivityTypeRepository.java   (sửa: JpaSpecificationExecutor, tìm theo code/tên)
├── repository/act/ActivityLogRepository.java   (sửa: đếm lượt dùng theo loại)
├── repository/profile/ChronicConditionRepository.java       (sửa)
├── repository/profile/UserChronicConditionRepository.java   (sửa: đếm theo bệnh)
└── common/ErrorCode.java                         (sửa: mã lỗi mục 5.3)

src/main/resources/db/migration/
└── V5__admin_catalog_management.sql              (mới)
```

Giữ phong cách hiện có: DTO là `record`, validation bằng Jakarta, constructor injection, `@Transactional` ở service, thời gian lấy từ bean `Clock`.

**Sửa code hiện có (không phải tính năng mới)**

- `ActivityLogServiceImpl`: C4 và dùng `ActivityCodeAliases`.
- `ChronicConditionServiceImpl`: C2.
- `MealPlanServiceImpl`, `HealthChatContextProvider`: C1.
- `VectorSimilarityEngine`, `RuleBasedMenuGenerator`: dùng `ChronicConditionRules`.
- `AdminAuditService`, `AdminAuditLogController`: `targetKey`.
- `GlobalExceptionHandler`: ánh xạ lỗi ràng buộc mới.

`category` trong entity vẫn là `String` để không làm vỡ các đoạn so sánh `"WALKING".equals(...)` và `ActivityMapper`; chỉ DTO dùng enum.

---

## 8. Giao diện

React admin panel, các màn hình mới:

| # | Màn hình | Đường dẫn gợi ý | Nội dung chính |
|---|---|---|---|
| 1 | Danh sách loại vận động | `/catalog/activity-types` | Bảng: tên, mã, nhóm, MET nhẹ/vừa/mạnh, có quãng đường, trạng thái, lượt dùng. Lọc theo nhóm và trạng thái, tìm kiếm, sắp theo thứ tự hiển thị. Nhãn "Lõi" cho mã lõi |
| 2 | Tạo/sửa loại vận động | `/catalog/activity-types/new`, `/catalog/activity-types/:code` | Form 3 ô MET, **bảng xem trước calo** (ví dụ 50/60/70/80 kg × 30 phút cho từng cường độ, công thức `MET × kg × phút / 60`, làm tròn 1 chữ số HALF_UP như backend), cảnh báo thay đổi MET > 30%, hộp xác nhận nhập lý do. Mã chỉ sửa được khi tạo |
| 3 | Danh sách bệnh mãn tính | `/catalog/chronic-conditions` | Bảng: tên, mã, mô tả, "Quy tắc thực đơn" (Lọc cứng / Giảm ưu tiên / Chưa có), số người dùng, trạng thái |
| 4 | Tạo/sửa bệnh mãn tính | `/catalog/chronic-conditions/new`, `/catalog/chronic-conditions/:id` | Banner cảnh báo khi `hasMenuRules = false`. Hộp xác nhận khi tắt bệnh, nêu `affectedUsers` và nói rõ quy tắc vẫn áp dụng cho họ |
| 5 | Lịch sử thay đổi | `/audit?targetType=ACTIVITY_TYPE&targetKey=...` | Dùng lại màn hình nhật ký audit của module 01 |

**Hành vi chung**

- Lỗi `VERSION_CONFLICT`: thông báo "Dữ liệu đã được người khác sửa" kèm nút tải lại, không ghi đè.
- Tắt mã lõi: nút bị vô hiệu hóa, chú thích lý do.
- Mọi hộp xác nhận thay đổi nhạy cảm yêu cầu nhập `reason` trước khi gửi.

---

## 9. Các bước triển khai

Ước lượng thô cho 1 lập trình viên đã quen code base, giả định kế hoạch 01 và 02 đã xong phần nền tảng.

| Giai đoạn | Việc chính | Ngày công |
|---|---|---|
| 0. Vá lỗi | Test tái hiện rồi sửa C1, C2, C4; tách `ActivityCodeAliases` và `ChronicConditionRules` | 1,5–2 |
| 1. Nền tảng | Migration `V5`, cập nhật entity, enum, mã lỗi, `targetKey` cho audit | 1–1,5 |
| 2. Bệnh mãn tính (CT-02) | API, tính `userCount`, `hasMenuRules`, audit | 2–3 |
| 3. Loại vận động (CT-01) | API, chính sách mã lõi, xác nhận đổi MET, đếm lượt dùng | 3–4 |
| 4. Giao diện admin | 4 màn hình và liên kết audit | 4–6 |
| 5. Kiểm thử, phát hành | Hoàn thiện test, Swagger, deploy | 1,5–2 |
| **Tổng** | | **13–18,5** |

**Checklist**

- [ ] GĐ0: test hồi quy C1 (người mắc `DIABETES_T2` vẫn bị lọc đường sau khi bệnh bị tắt); sửa C1, C2, C4
- [ ] GĐ0: `ActivityCodeAliases` giữ nguyên hành vi `normalizeCode` (test so sánh 25 alias)
- [ ] GĐ1: `V5` chạy sạch trên DB có dữ liệu; Hibernate validate qua; `GlobalExceptionHandler` ánh xạ lỗi mới
- [ ] GĐ2: danh sách, chi tiết, tạo, sửa, tắt/bật bệnh; `userCount` chỉ là số lượng
- [ ] GĐ3: danh sách, chi tiết, tạo, sửa, tắt/bật loại vận động; chặn mã lõi; `confirmLargeChange`
- [ ] GĐ4: bốn màn hình, bảng xem trước calo, xử lý `VERSION_CONFLICT`
- [ ] GĐ5: test, Swagger, tài liệu

**Thứ tự bắt buộc:** GĐ0 trước GĐ2 (không mở API tắt bệnh khi C1 chưa vá). CT-01 và CT-02 độc lập nhau nên có thể làm song song sau GĐ1.

Nếu cần ra sớm: GĐ 0–2 trước, vì CT-02 đi kèm vá lỗi an toàn. CT-01 làm sau.

---

## 10. Kiểm thử

Theo mẫu `AdminUserManagementIntegrationTest` hiện có.

| Nhóm | Trường hợp chính |
|---|---|
| Hồi quy C1 | Người dùng có `DIABETES_T2`, admin tắt bệnh, tạo thực đơn vẫn loại món > 10 g đường/khẩu phần; ngữ cảnh chat vẫn có bệnh này |
| Hồi quy C2 | PUT thêm bệnh đã tắt thì `INVALID_CONDITION`; PUT giữ nguyên bệnh đã tắt mà người dùng đang có thì thành công; `conditionId` trùng không gây 500 |
| Hồi quy C4 | Sửa ghi chú của log thuộc loại đã tắt thành công; đổi sang loại đã tắt thì vẫn `ACTIVITY_TYPE_UNKNOWN` |
| Hợp đồng alias | Mỗi alias trong `ActivityCodeAliases` trỏ tới mã tồn tại trong seed và nằm trong tập lõi; các alias cũ cho kết quả giống trước khi tách |
| Chính sách MET | Sai thứ tự `light ≤ moderate ≤ vigorous`; MET ngoài `(0, 25]`; đổi > 30% thiếu `confirmLargeChange` → 422; đủ thì thành công; MET mới chỉ áp dụng cho log mới, log cũ giữ `met` cũ |
| Chính sách mã lõi | Tắt mã lõi → `ACTIVITY_TYPE_PROTECTED`; mã không lõi tắt được rồi bật lại |
| Nhóm | Đổi sang hoặc từ `WALKING`/`RUNNING` → `CATEGORY_CHANGE_NOT_ALLOWED`; đổi giữa các nhóm khác được |
| Tính duy nhất | Tạo trùng `code`, trùng tên khác hoa/thường (cả hai danh mục) → 409 đúng mã lỗi |
| Khóa lạc quan | Hai lần sửa cùng `version` → lần hai nhận `VERSION_CONFLICT` |
| Bệnh mới | Tạo bệnh mới: `hasMenuRules = false`; tạo thực đơn cho người mắc bệnh đó không đổi so với không mắc; `name` có xuống dòng bị từ chối |
| Quyền | Người dùng thường → 403; admin bị vô hiệu hóa → 403; không có token → 401 |
| Audit | Mỗi thao tác ghi đúng `action`, `targetType`, `targetKey`/`targetId`, metadata trước/sau; yêu cầu không làm đổi dữ liệu thì không ghi |
| Migration | `V5` chạy trên DB sau `V1`–`V4` có seed; các `CHECK` và unique index tồn tại; không làm đổi dữ liệu ngoài hai lệnh `UPDATE` tên |
| Riêng tư | Không endpoint nào trả danh sách người dùng theo bệnh; `userCount` là số |

---

## 11. Triển khai

1. **Kiểm tra dữ liệu trước khi chạy `V5`** trên DB thật (mong đợi 0 dòng cho mỗi truy vấn):

   ```sql
   SELECT code, category FROM activity_types
   WHERE category NOT IN ('WALKING','RUNNING','CYCLING','SWIMMING','MIND_BODY','SPORT','GYM','CARDIO','OTHER');

   SELECT code FROM activity_types
   WHERE (met_light IS NOT NULL AND met_light > met_moderate)
      OR (met_vigorous IS NOT NULL AND met_vigorous < met_moderate)
      OR (met_light IS NOT NULL AND (met_light <= 0 OR met_light > 25))
      OR (met_vigorous IS NOT NULL AND (met_vigorous <= 0 OR met_vigorous > 25));

   SELECT code FROM activity_types WHERE code !~ '^[A-Z][A-Z0-9_]{1,39}$';
   SELECT code FROM chronic_conditions WHERE code !~ '^[A-Z][A-Z0-9_]{1,49}$';

   SELECT lower(name_vi), count(*) FROM activity_types GROUP BY 1 HAVING count(*) > 1;  -- sau hai lệnh UPDATE tên trong V5
   SELECT lower(name),    count(*) FROM chronic_conditions GROUP BY 1 HAVING count(*) > 1;
   ```

2. Sao lưu DB, chạy `V5`, rồi triển khai backend, sau đó mới bật giao diện admin.
3. Rollback: `V5` chỉ thêm cột, ràng buộc và index; quay lại bản code cũ không bị lỗi. Nếu cần gỡ hẳn thì viết migration đảo ngược, không sửa `V5`.
4. Không đổi hình dạng response công khai (D13), nên app mobile hiện có không cần cập nhật. Riêng C3 (cường độ nhẹ/mạnh) cần thống nhất với mobile trước khi admin điền MET nhẹ/mạnh.
5. Theo dõi sau phát hành: tỉ lệ `ACTIVITY_TYPE_UNKNOWN`, số lượng `VERSION_CONFLICT`, và nhật ký audit của hai nhóm thao tác mới.

---

## 12. Tiêu chí hoàn thành

- [ ] C1, C2, C4 đã vá, có test hồi quy; tắt một bệnh không làm mất ràng buộc thực đơn của người đã mắc.
- [ ] `V5` chạy sạch trên DB có seed; Hibernate validate qua.
- [ ] CT-01: danh sách, chi tiết, tạo, sửa MET, tắt/bật; mã lõi không tắt được; đổi MET lớn cần xác nhận.
- [ ] CT-02: danh sách, chi tiết, tạo, sửa, tắt/bật; cờ `hasMenuRules` đúng; chỉ có `userCount`.
- [ ] Không có API xóa; không đổi được `code`.
- [ ] Mọi thao tác ghi đều có audit kèm trước/sau và `reason` khi bắt buộc.
- [ ] `VERSION_CONFLICT` xử lý được ở cả API và giao diện.
- [ ] Response công khai `GET /api/activity-types` và `GET /api/v1/chronic-conditions` không đổi hình dạng.
- [ ] Swagger mô tả đủ endpoint và mã lỗi mới.
- [ ] Bộ test ở mục 10 qua trong CI.

---

## 13. Điểm cần bạn chốt

| # | Câu hỏi | Mặc định trong kế hoạch |
|---|---|---|
| 1 | Chặn tắt 16 mã lõi của alias có hợp lý không? Hay cho tắt kèm cảnh báo? | Chặn tắt, vẫn sửa được MET |
| 2 | Có cần admin **tạo** loại vận động mới, hay chỉ sửa và ẩn các loại sẵn có? | Có tạo (mục 5.1) |
| 3 | Ngưỡng cần xác nhận khi đổi MET | 30% |
| 4 | Ai và dựa nguồn nào để xác minh MET của 70 loại đang "chờ xác minh Compendium"? Có điền `metLight`/`metVigorous` cho loại nào trước? | Admin tự nhập; ưu tiên 12 loại gốc. Cần người hiểu lĩnh vực |
| 5 | Có ẩn hàng loạt loại ít phù hợp thị trường Việt Nam (tuyết, săn bắn, ...) ngay trong `V5` không? | Không, để admin tự ẩn |
| 6 | Bệnh mới có cần ảnh hưởng thực đơn không? Nếu có, làm bảng quy tắc dạng dữ liệu (kế hoạch riêng) hay tiếp tục hard-code? | Giữ hard-code, bệnh mới chỉ lưu hồ sơ và đưa vào chat |
| 7 | Tên thay thế cho cặp "Bóng vợt" (`LACROSSE`, `RACQUETBALL`) | "Bóng vợt Lacrosse", "Bóng vợt Racquetball" |
| 8 | Có thêm index `activity_logs (activity_type)` trên bảng ghi nhiều không? | Có, tạo ở migration riêng nếu bảng lớn |
| 9 | Ai duyệt nội dung `description` bệnh mãn tính? Mọi `ADMIN` được sửa hay cần vai trò riêng (hiện chỉ có `ADMIN` và `USER`)? | Mọi `ADMIN`, có audit |
| 10 | App mobile có cache danh mục phía client không? Có cần `ETag`/`Cache-Control` cho hai endpoint công khai? | Không làm trong kế hoạch này |
| 11 | Mobile hiện xử lý cường độ nhẹ/mạnh thế nào khi MET là `null`? | Cần xác nhận với mobile trước khi điền MET nhẹ/mạnh |
