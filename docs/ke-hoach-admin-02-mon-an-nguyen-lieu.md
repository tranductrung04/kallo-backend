# Kế hoạch triển khai Admin Panel – 02. Món ăn và nguyên liệu (Food & Ingredient Management)

> Repo: `tranductrung04/kallo-backend` · đối chiếu tại commit `58aae0e` · ngày lập: 30/11/2026
> Phụ thuộc kế hoạch 01: bảng `admin_audit_logs` (migration `V3`), `AdminAuditService`, `ActiveAdminAuthorizationManager`.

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
| FM-01 | Thêm, sửa, ẩn món hệ thống | View Foods, Add Food, Update Food, Hide/Restore Food, Upload Food Image |
| FM-02 | Nguyên liệu, công thức, cờ dị ứng | Manage Ingredients, Edit Recipe, Flag Allergen |
| FM-03 | Ánh xạ class nhận diện | Map AI Food Class |
| FM-04 | Rà soát món mã vạch và mã tra không ra | Review Barcode Foods, View Missing Barcodes |
| FM-05 | Import/export CSV | Import Data, Export Data |
| FM-06 | Duyệt món người dùng đề xuất | Review Submitted Foods (Approve/Reject). Phía User: Submit Food |

**Ngoài phạm vi:** huấn luyện lại model, tự crawl giá, admin xem tự do món riêng của người dùng, xóa cứng món hoặc nguyên liệu.

---

## 2. Hiện trạng

### 2.1. Dữ liệu seed

Kết quả chạy `V1` và `V2` trên PostgreSQL 16 cục bộ (dự án dùng 17):

| Chỉ số | Giá trị |
|---|---|
| Món hệ thống | 167 |
| Món có `vietfood_class_id` | 67 (dùng hết dải 0–67, trừ 27) |
| Món có ảnh | **0** |
| Món có giá tham khảo | 167 (3.000 – 180.000đ) |
| Món **không có liên kết nguyên liệu nào** | **110** |
| Nguyên liệu | 10, đều là nhóm dị ứng |

Dữ liệu seed đạt các giới hạn dinh dưỡng đề xuất ở mục 5.1. SQL migration `V4` ở mục 4 cũng đã chạy thử thành công trên dữ liệu này (sinh đủ 67 nhãn, không trùng).

### 2.2. Cách hệ thống đang dùng dữ liệu món

Đây là các ràng buộc admin panel phải tôn trọng.

| Nơi dùng | Hành vi |
|---|---|
| Tìm kiếm | Món chung (`owner_user_id IS NULL`) và món của chính user, chưa xóa. **Không lọc `is_verified`** |
| Nhận diện ảnh | Khớp theo **tên món** (khớp đúng, rồi khớp mờ ≥ 0.45), **không dùng `vietfood_class_id`** |
| Gợi ý thực đơn | Chỉ món `source = SYSTEM` (và món riêng nếu chọn). Dùng `feature_vector`, `suitable_meal_types`, `reference_price_vnd` |
| Gợi ý thực đơn | Có hardcode class id 11, 25, 30, 47, 56 để phân vai món |
| Cảnh báo dị ứng | Chỉ dựa trên `food_ingredients` → nguyên liệu chung, đang hoạt động, `is_allergen` |
| Nhật ký ăn | Lưu snapshot dinh dưỡng. Khi user **sửa** log cũ, snapshot được tính lại từ món hiện tại |
| Món đã ẩn | Không ghi log mới được; áp dụng thực đơn đã lưu có chứa món đó sẽ báo `FOOD_ITEM_DELETED` |

### 2.3. Lỗi và thiếu sót phát hiện khi đọc code

Chưa chạy được ứng dụng để tái hiện (môi trường của mình không tải được thư viện Maven). Mỗi lỗi cần một test tái hiện trước khi sửa.

| # | Mức độ | Vấn đề | Hệ quả |
|---|---|---|---|
| B1 | **Cao** | `getFoodByBarcode` là `@Transactional`, lưu `BarcodeMiss` rồi ném `BusinessException` (RuntimeException) nên transaction rollback | Bảng `barcode_misses` gần như chắc chắn **luôn rỗng**. Không có dữ liệu để rà soát, và mã lỗi bị gọi lại Open Food Facts mỗi lần |
| B2 | **Cao** | `OpenFoodFactsClient` trả `Optional.empty()` cho cả timeout, lỗi mạng và không tìm thấy | Sửa B1 xong, một lần timeout sẽ chặn mã đó 7 ngày |
| B3 | **Cao** | Tra mã vạch chỉ tìm món chưa xóa | Admin ẩn món sai, lần quét sau món được **tạo lại** từ Open Food Facts |
| B4 | Cao (an toàn) | Không phân biệt được "món không có chất gây dị ứng" và "chưa ai kiểm tra" | 110 món seed không bao giờ sinh cảnh báo dị ứng |
| B5 | Trung bình | Dữ liệu Open Food Facts không được kiểm tra; thiếu số thì thành 0; lưu với `is_verified = true` | Món 0 kcal xuất hiện cho mọi người; chuỗi hoặc số quá lớn gây lỗi 500 |
| B6 | Trung bình | `CustomFoodRequest` không có giới hạn trên, `suitableMealTypes` nhận chuỗi bất kỳ | Số quá lớn gây lỗi 500; dữ liệu bữa ăn rác |
| B7 | Thấp | `BarcodeMissRepository.deleteExpired` không được gọi | Bảng cache phình (sau khi sửa B1) |

---

## 3. Quyết định thiết kế

| # | Quyết định | Lý do |
|---|---|---|
| D1 | "Ẩn" = đặt `deleted_at`, khôi phục được, không xóa cứng | `user_food_logs`, `meal_plan_foods` tham chiếu `foods` |
| D2 | `is_verified` = "đã được admin rà soát". Món user và món OFF mới tạo là `false` | Hiện mọi món đều `true` nên cờ vô nghĩa |
| D3 | Duyệt món = **tạo bản sao** `SYSTEM`; món gốc của user giữ nguyên | Log cũ không đổi; xóa tài khoản không kéo theo món chung |
| D4 | Chỉ duyệt món **user chủ động đề xuất** | Món riêng là dữ liệu cá nhân |
| D5 | Thêm `nutrition_mode`: `MANUAL` (mặc định) hoặc `RECIPE` | 10 nguyên liệu seed chỉ để đánh dấu dị ứng. Tự tính lại từ chúng sẽ **phá số liệu** của món hệ thống |
| D6 | Nhận diện tra theo bảng `ai_food_classes` trước, khớp tên là dự phòng | Để ánh xạ class có tác dụng thật, và đổi tên món không làm hỏng nhận diện |
| D7 | Giữ `barcode_misses` làm cache TTL, thêm bảng thống kê bền `barcode_lookup_failures` | Cache hết hạn không phù hợp để làm danh sách việc |
| D8 | Món OFF sau rà soát vẫn giữ `source = OFF` | Giữ ghi nhận nguồn dữ liệu. Hệ quả: không vào gợi ý thực đơn |
| D9 | Khóa lạc quan bằng cột `version` | Tránh 2 admin ghi đè nhau |
| D10 | CSV 2 bước (chạy thử rồi ghi), toàn bộ hoặc không gì cả | Tránh dữ liệu nhập dở |

---

## 4. Cơ sở dữ liệu

File mới: `src/main/resources/db/migration/V4__admin_food_management.sql`

```sql
ALTER TABLE foods
    ADD COLUMN version              INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN nutrition_mode       VARCHAR(10) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN allergen_reviewed_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_foods_nutrition_mode CHECK (nutrition_mode IN ('MANUAL', 'RECIPE'));

ALTER TABLE ingredients
    ADD COLUMN version INTEGER NOT NULL DEFAULT 0;

-- D2: món của user và món lấy từ Open Food Facts chưa được ai rà soát
UPDATE foods SET is_verified = FALSE
WHERE owner_user_id IS NOT NULL OR source = 'OFF';

-- D6: nhãn model AI -> class id
CREATE TABLE ai_food_classes (
    class_id   INTEGER PRIMARY KEY CHECK (class_id BETWEEN 0 AND 67 AND class_id <> 27),
    label      VARCHAR(255) NOT NULL UNIQUE,   -- đã chuẩn hóa: thường, không dấu
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

INSERT INTO ai_food_classes (class_id, label)
SELECT vietfood_class_id, name_unaccented
FROM foods
WHERE vietfood_class_id IS NOT NULL;

-- D7
CREATE TABLE barcode_lookup_failures (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    barcode       VARCHAR(64) NOT NULL UNIQUE,
    miss_count    INTEGER     NOT NULL DEFAULT 1,
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    status        VARCHAR(10) NOT NULL DEFAULT 'OPEN'
                  CHECK (status IN ('OPEN', 'RESOLVED', 'IGNORED')),
    food_id       UUID REFERENCES foods (id) ON DELETE SET NULL
);
CREATE INDEX idx_barcode_failures_queue
    ON barcode_lookup_failures (status, miss_count DESC, last_seen_at DESC);

-- FM-06
CREATE TABLE food_submissions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    food_id           UUID        NOT NULL REFERENCES foods (id) ON DELETE CASCADE,
    user_id           UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status            VARCHAR(10) NOT NULL DEFAULT 'PENDING'
                      CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    snapshot          JSONB       NOT NULL,    -- nội dung tại lúc gửi
    published_food_id UUID REFERENCES foods (id),
    reviewed_by       UUID,
    reviewed_at       TIMESTAMPTZ,
    reject_reason     VARCHAR(500),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_food_submissions_pending ON food_submissions (food_id) WHERE status = 'PENDING';
CREATE INDEX idx_food_submissions_queue ON food_submissions (status, created_at);
CREATE INDEX idx_food_submissions_user  ON food_submissions (user_id, created_at DESC);
```

Nhãn trong `ai_food_classes` được suy ra từ tên món seed. **Phải đối chiếu với danh sách nhãn thật của AI service** (không nằm trong repo này) trước khi bật D6.

---

## 5. Đặc tả API

Quy ước như kế hoạch 01: `ApiResponse`, `PageResponse`, `page` từ 0, `size` tối đa 100. Mọi API ghi đều tạo audit log.

### 5.1. FM-01: Món ăn

| Method | Endpoint | Ghi chú |
|---|---|---|
| GET | `/api/admin/foods` | Danh sách và bộ lọc |
| GET | `/api/admin/foods/{id}` | Gồm công thức, `version`, số liệu sử dụng |
| POST | `/api/admin/foods` | Tạo món chung, `is_verified = true` |
| PUT | `/api/admin/foods/{id}` | Bắt buộc gửi `version` |
| POST | `/api/admin/foods/{id}/hide` | Body `{reason}` |
| POST | `/api/admin/foods/{id}/restore` | |
| POST | `/api/admin/foods/{id}/image` | multipart, JPEG/PNG, ≤ 2MB |
| DELETE | `/api/admin/foods/{id}/image` | |

Các endpoint này **chỉ thao tác trên món chung** (`owner_user_id IS NULL`). Món riêng trả `FOOD_NOT_FOUND`.

**Bộ lọc:** `q` (không dấu), `category`, `source` (SYSTEM, OFF), `visibility` (ACTIVE mặc định, HIDDEN, ALL), `verified`, `hasImage`, `hasPrice`, `hasIngredients`, `allergenReviewed`, `mapped`, `sort` (`name`, `updatedAt`, `createdAt`).

**Body tạo/sửa**

```json
{
  "name": "Cơm tấm sườn",
  "category": "RICE",
  "defaultServingName": "1 đĩa",
  "defaultServingGrams": 400,
  "per100g": { "calories": 170, "protein": 8.5, "carbs": 22, "fat": 5.5, "sugar": 1.2, "fiber": 0.8 },
  "suitableMealTypes": ["BREAKFAST", "LUNCH", "DINNER"],
  "referencePriceVnd": 40000,
  "barcode": null,
  "featureVector": [0, 1, 0, 1, 0, 0, 0, 0.5, 0, 0, 0.1, 0.5],
  "version": 3
}
```

**Kiểm tra dữ liệu**

| Trường | Quy tắc |
|---|---|
| `name`, `defaultServingName` | Bắt buộc; ≤ 255 và ≤ 100 ký tự |
| `defaultServingGrams` | 1 – 5000 |
| `calories` | 0 – 950 trên 100g |
| `protein + carbs + fat` | ≤ 105 |
| `sugar`, `fiber` | ≥ 0; `sugar ≤ carbs` |
| Giá trị mỗi khẩu phần | Server tự tính, không nhận từ client; kiểm tra không vượt kiểu cột |
| `suitableMealTypes` | Ít nhất 1, thuộc enum `MealType` |
| `referencePriceVnd` | null hoặc ≥ 0 |
| `featureVector` | Đúng 12 phần tử trong [0, 1] |
| `barcode` | `^[0-9A-Za-z-]{3,64}$`, không trùng món chung đang hiện |
| Tên trùng | Trả `DUPLICATE_FOOD_NAME`; cho phép bỏ qua bằng `?allowDuplicateName=true` |

Thứ tự 12 chiều của `featureVector`: nước, khô, bò, heo, gia cầm, hải sản, chay, chiên/béo, hấp/luộc, cay, ngọt, giàu đạm. Vector toàn 0 được coi là trung tính khi gợi ý.

**Ẩn món**

1. Đặt `deleted_at`.
2. Nếu có `vietfood_class_id`: gỡ về null (cột `UNIQUE` tính cả dòng đã ẩn), ghi giá trị cũ vào audit.
3. Trước khi xác nhận, giao diện hiển thị số thực đơn đã lưu đang chứa món (lấy từ API chi tiết).

Khôi phục: nếu barcode đã bị món khác dùng thì trả `DUPLICATE_BARCODE`. Class id không tự gán lại.

**Ảnh:** thêm hàm upload cho món hệ thống vào `FoodImageStorageService`, key `foods/system/{foodId}/{uuid}.ext`.

### 5.2. FM-02: Nguyên liệu, công thức, dị ứng

| Method | Endpoint |
|---|---|
| GET | `/api/admin/ingredients?q=&allergen=&active=` |
| GET | `/api/admin/ingredients/{id}` (kèm số món và số user liên quan) |
| POST | `/api/admin/ingredients` |
| PUT | `/api/admin/ingredients/{id}` |
| POST | `/api/admin/ingredients/{id}/deactivate` |
| POST | `/api/admin/ingredients/{id}/activate` |
| PUT | `/api/admin/foods/{id}/ingredients` |

Chỉ thao tác trên nguyên liệu chung. `code` bắt buộc, dạng `UPPER_SNAKE`, duy nhất. Ràng buộc dinh dưỡng giống `CustomIngredientRequest`.

**Cập nhật công thức**

```json
{
  "version": 3,
  "nutritionMode": "MANUAL",
  "allergenReviewed": true,
  "items": [
    { "ingredientId": "00000000-0000-0000-0000-000000000006", "quantityGrams": 70 }
  ]
}
```

- Thay toàn bộ danh sách; không cho trùng nguyên liệu.
- `items` rỗng kèm `allergenReviewed = true` nghĩa là "đã kiểm tra, không có chất gây dị ứng".
- `MANUAL`: giữ nguyên số dinh dưỡng; `quantityGrams` được để trống.
- `RECIPE`: mọi dòng phải có `quantityGrams`; server tính lại bằng `FoodNutritionCalculator`. Giao diện **xem trước số mới** rồi mới cho lưu.

**Sửa số liệu nguyên liệu:** chỉ tính lại món chung có `nutrition_mode = RECIPE`. Trả về số món bị ảnh hưởng.

### 5.3. FM-03: Ánh xạ class nhận diện

| Method | Endpoint | Chức năng |
|---|---|---|
| GET | `/api/admin/ai-classes` | 67 class, nhãn, món đang gán |
| PUT | `/api/admin/ai-classes/{classId}` | `{ "label": "com tam", "foodId": "..." }`, `foodId` null là gỡ |

- Món đích phải là món chung, đang hiện.
- Một món chỉ giữ 1 class. Chuyển class trong một transaction: gỡ món cũ, **flush**, gán món mới.
- Cảnh báo khi đổi class 11, 25, 30, 47, 56 vì ảnh hưởng gợi ý thực đơn.

**Sửa `FoodRecognitionServiceImpl`**

1. Chuẩn hóa nhãn bằng `normalizeLabel`.
2. Tra `ai_food_classes.label` → `class_id` → món có class đó và chưa ẩn.
3. Không thấy thì khớp tên như hiện tại.

### 5.4. FM-04: Mã vạch

**Sửa luồng tra cứu (B1, B2, B3)**

```text
1. Có món chung đang hiện với mã này        -> trả món
2. Có món chung ĐÃ ẨN với mã này            -> BARCODE_NOT_FOUND, không gọi OFF
3. Cache miss còn hạn                       -> tăng miss_count, BARCODE_NOT_FOUND
4. Gọi Open Food Facts
   a. Tìm thấy, dữ liệu hợp lệ              -> lưu, is_verified = false
   b. Không tìm thấy (404 hoặc status = 0)  -> ghi cache + thống kê, BARCODE_NOT_FOUND
   c. Timeout, lỗi mạng, 5xx, 429           -> KHÔNG ghi cache, trả BARCODE_LOOKUP_UNAVAILABLE (503)
```

- Ghi cache và thống kê trong transaction `REQUIRES_NEW` (đặt ở bean riêng) để không bị rollback.
- `OpenFoodFactsClient` trả kết quả 3 trạng thái: `FOUND`, `NOT_FOUND`, `UNAVAILABLE`.
- Hợp lệ (B5): có tên và kcal, số trong giới hạn cột, cắt chuỗi quá dài. Không hợp lệ thì xử lý như không tìm thấy.
- App mobile cần xử lý mã lỗi 503 mới.

| Method | Endpoint | Chức năng |
|---|---|---|
| GET | `/api/admin/foods?source=OFF&verified=false` | Hàng đợi rà soát |
| POST | `/api/admin/foods/{id}/verify` | Đánh dấu đã rà soát (sửa dữ liệu bằng PUT trước đó) |
| GET | `/api/admin/barcode-failures?status=OPEN` | Mã tra không ra, xếp theo số lần quét |
| PATCH | `/api/admin/barcode-failures/{id}` | `{status, foodId}` |

Khi admin tạo hoặc sửa món có barcode khớp: chuyển dòng thống kê sang `RESOLVED` và xóa cache trong `barcode_misses`.

### 5.5. FM-05: Import/export CSV

| Method | Endpoint |
|---|---|
| GET | `/api/admin/exports/{type}` |
| POST | `/api/admin/imports/{type}?dryRun=true` |

`type`: `foods`, `ingredients`, `food-ingredients`.

| File | Cột |
|---|---|
| `foods.csv` | `id, version, name, category, serving_name, serving_grams, kcal_100g, protein_100g, carbs_100g, fat_100g, sugar_100g, fiber_100g, meal_types, price_vnd, barcode, feature_vector` |
| `ingredients.csv` | `id, version, code, name, kcal_100g, protein_100g, carbs_100g, fat_100g, sugar_100g, fiber_100g, is_allergen` |
| `food-ingredients.csv` | `food_id, ingredient_code, quantity_grams` |

- `meal_types` và `feature_vector` phân tách bằng `|`.
- `id` trống là tạo mới; có `id` là cập nhật và phải khớp `version`.
- `food-ingredients` thay toàn bộ công thức của mỗi món xuất hiện trong file, không đặt `allergen_reviewed_at`.
- UTF-8 có BOM để Excel đọc đúng tiếng Việt.
- Tối đa 2MB (giới hạn multipart hiện tại) và 5.000 dòng.
- Ô xuất ra bắt đầu bằng `=`, `+`, `-`, `@` được thêm `'` phía trước để chống CSV injection.
- Import không hạ được cờ dị ứng và không ẩn được món; hai việc này làm trên giao diện.
- `dryRun=true` trả `{toCreate, toUpdate, unchanged, errors:[{row, column, message}]}`.
- `dryRun=false` kiểm tra lại toàn bộ; có 1 lỗi thì không ghi gì.
- Dùng Apache Commons CSV (thêm dependency).

### 5.6. FM-06: Đề xuất và duyệt món

**Phía người dùng** (cần thay đổi app mobile)

| Method | Endpoint | Ghi chú |
|---|---|---|
| POST | `/api/food-submissions` | `{foodId, consent: true}` |
| GET | `/api/food-submissions` | Đề xuất của tôi, kèm lý do từ chối |
| DELETE | `/api/food-submissions/{id}` | Hủy khi còn `PENDING` |

- Chỉ chủ món, món `USER_CUSTOM` chưa xóa.
- Tối đa 1 đề xuất `PENDING` mỗi món và 5 đề xuất mỗi ngày mỗi user.
- Màn hình đồng ý phải nói rõ tên, dinh dưỡng, công thức, ảnh sẽ công khai.

**Phía admin**

| Method | Endpoint |
|---|---|
| GET | `/api/admin/food-submissions?status=PENDING` |
| GET | `/api/admin/food-submissions/{id}` (kèm các món tên gần giống) |
| POST | `/api/admin/food-submissions/{id}/approve` |
| POST | `/api/admin/food-submissions/{id}/reject` (`{reason}`) |

Duyệt:

1. Khóa dòng đề xuất, phải còn `PENDING`.
2. Admin gửi dữ liệu món đã chỉnh (body như tạo món) và danh sách nguyên liệu **chung**.
3. Nguyên liệu riêng của user trong công thức phải được thay bằng nguyên liệu chung hoặc bỏ.
4. Bắt buộc xác nhận `allergenReviewed = true`.
5. Tạo món `SYSTEM`, `owner_user_id = null`, `is_verified = true`.
6. Sao chép ảnh sang `foods/system/...` (thêm `copy` vào `StorageService`). Ảnh là URL ngoài thì admin tải ảnh khác lên.
7. Cập nhật đề xuất, ghi audit, gửi thông báo cho user sau commit.

### 5.7. Mã lỗi mới

| Mã | HTTP |
|---|---|
| `DUPLICATE_BARCODE`, `DUPLICATE_FOOD_NAME`, `INGREDIENT_CODE_EXISTS` | 409 |
| `VERSION_CONFLICT` | 409 |
| `INGREDIENT_IN_USE` | 409 |
| `SUBMISSION_ALREADY_PENDING`, `SUBMISSION_NOT_PENDING` | 409 |
| `SUBMISSION_NOT_FOUND`, `AI_CLASS_NOT_FOUND` | 404 |
| `CSV_INVALID` | 400 |
| `BARCODE_LOOKUP_UNAVAILABLE` | 503 |

`GlobalExceptionHandler` hiện trả 500 cho mọi lỗi ràng buộc trừ email. Cần ánh xạ thêm `uq_foods_shared_barcode`, `uq_ingredients_system_code` và lỗi khóa lạc quan.

---

## 6. Quy tắc nghiệp vụ và an toàn dữ liệu

### 6.1. Dị ứng (ưu tiên cao nhất)

- **Không** cho tắt hoạt động hoặc bỏ `is_allergen` của nguyên liệu đang có trong `user_allergies` hoặc đang gắn với món: trả `INGREDIENT_IN_USE`. Nếu cho phép, cảnh báo và bộ lọc dị ứng sẽ tắt âm thầm.
- Gỡ nguyên liệu dị ứng khỏi món phải xác nhận 2 bước và ghi audit cả danh sách trước, sau.
- Đổi công thức thì cập nhật `allergen_reviewed_at` theo cờ `allergenReviewed` (false thì đặt null).
- Việc vận hành bắt buộc: rà soát 110 món chưa có liên kết nguyên liệu.
- Seed chỉ có 10 nhóm dị ứng; muốn thêm nhóm mới phải kiểm tra màn hình chọn dị ứng trên app.

### 6.2. Audit

| Action | Metadata |
|---|---|
| `FOOD_CREATED`, `FOOD_UPDATED` | Các trường thay đổi (trước/sau) |
| `FOOD_HIDDEN`, `FOOD_RESTORED`, `FOOD_VERIFIED` | Class id cũ nếu có |
| `RECIPE_UPDATED` | Danh sách trước/sau |
| `INGREDIENT_CREATED`, `INGREDIENT_UPDATED`, `INGREDIENT_STATUS_CHANGED` | Trước/sau |
| `AI_CLASS_MAPPED` | `classId`, món cũ, món mới |
| `BARCODE_STATUS_CHANGED` | |
| `DATA_IMPORTED` | Loại file, số dòng, hash file |
| `SUBMISSION_APPROVED`, `SUBMISSION_REJECTED` | `publishedFoodId` hoặc lý do |

`target_id` trong bảng audit là `NOT NULL`: với import dùng một UUID cho mỗi đợt; với ánh xạ class dùng id món bị tác động.

### 6.3. Vá API người dùng (B6)

- Thêm giới hạn trên cho `CustomFoodRequest`, `RecipeFoodRequest`, `RecipeItemRequest`.
- Đổi `List<String> suitableMealTypes` sang kiểm tra theo enum.
- Món custom và recipe mới: `is_verified = false`.

---

## 7. Cấu trúc mã nguồn

Gốc: `src/main/java/com/healthcare/kallo/`

**File mới**

```text
controller/admin/AdminFoodController.java
controller/admin/AdminIngredientController.java
controller/admin/AdminAiClassController.java
controller/admin/AdminBarcodeController.java
controller/admin/AdminDataTransferController.java
controller/admin/AdminFoodSubmissionController.java
controller/food/FoodSubmissionController.java
service/admin/AdminFoodService.java
service/admin/AdminIngredientService.java
service/admin/AdminAiClassService.java
service/admin/CsvImportService.java
service/admin/CsvExportService.java
service/food/FoodSubmissionService.java
service/food/BarcodeMissRecorder.java          # REQUIRES_NEW
model/food/AiFoodClass.java
model/food/BarcodeLookupFailure.java
model/food/FoodSubmission.java
model/food/enums/NutritionMode.java
repository/food/ (repository tương ứng, FoodSpecifications)
dto/request/admin/, dto/response/admin/
```

**File sửa**

| File | Nội dung |
|---|---|
| `model/food/Food.java`, `Ingredient.java` | `@Version`, cột mới |
| `service/food/impl/FoodServiceImpl.java` | `is_verified = false`; tách phần tính khẩu phần đang lặp lại |
| `service/food/impl/BarcodeServiceImpl.java` | Luồng mới ở 5.4 |
| `service/food/client/OpenFoodFactsClient.java` | 3 trạng thái, kiểm tra dữ liệu |
| `service/food/FoodImageStorageService.java` | Ảnh món hệ thống |
| `service/auth/StorageService.java`, `impl/MinioStorageService.java` | `copy` |
| `service/nutri/impl/FoodRecognitionServiceImpl.java` | Tra `ai_food_classes` |
| `service/sys/SysMaintenanceJob.java` | Dọn cache miss hết hạn |
| `dto/request/food/*` | Ràng buộc dữ liệu |
| `common/ErrorCode.java`, `exception/GlobalExceptionHandler.java` | Mã lỗi mới |

---

## 8. Giao diện

| Màn hình | Nội dung chính |
|---|---|
| Danh sách món | Bộ lọc; huy hiệu: thiếu ảnh, thiếu giá, chưa rà soát dị ứng, đã ẩn |
| Chi tiết/sửa món | Tab: Thông tin · Dinh dưỡng (tự tính theo khẩu phần) · Công thức và dị ứng · Thuộc tính gợi ý (12 thanh trượt) · Lịch sử |
| Nguyên liệu | Danh sách, form, số món và số user bị ảnh hưởng |
| Ánh xạ AI | Bảng 67 class, ô chọn món, cảnh báo class đặc biệt |
| Mã vạch | Tab "Chờ rà soát" và "Tra không ra" (nút Tạo món điền sẵn barcode) |
| Import/Export | Tải file mẫu, chạy thử, bảng lỗi theo dòng, xác nhận ghi |
| Duyệt đề xuất | So sánh bản đề xuất với món gần giống, form chỉnh trước khi duyệt |

Khi gặp `VERSION_CONFLICT`: giữ dữ liệu đang nhập, cho tải bản mới để so sánh.

---

## 9. Các bước triển khai

Ước lượng thô cho 1 lập trình viên đã quen code base, giả định kế hoạch 01 đã xong phần nền tảng.

| Giai đoạn | Việc chính | Ngày công |
|---|---|---|
| 0. Vá lỗi | Test tái hiện, sửa B1–B3, B5–B7 | 1,5–2 |
| 1. Nền tảng | Migration `V4`, entity, mã lỗi | 1–1,5 |
| 2. Nguyên liệu và dị ứng | FM-02, quy tắc 6.1 | 2–3 |
| 3. Món hệ thống | FM-01, ảnh | 3–4 |
| 4. AI class và mã vạch | FM-03, FM-04 | 2–3 |
| 5. CSV | FM-05 | 2–3 |
| 6. Đề xuất món | FM-06, phần app mobile | 3–4 |
| 7. Giao diện admin | 7 màn hình | 7–10 |
| 8. Kiểm thử, phát hành | Hoàn thiện test, Swagger, deploy | 2 |
| **Tổng** | | **23,5–32,5** |

**Checklist**

- [ ] GĐ0: test tái hiện B1; sửa luồng mã vạch; ràng buộc DTO; job dọn cache
- [ ] GĐ1: `V4` chạy sạch trên DB có dữ liệu; Hibernate validate qua
- [ ] GĐ2: CRUD nguyên liệu; công thức; chặn `INGREDIENT_IN_USE`
- [ ] GĐ3: danh sách, CRUD, ẩn/khôi phục, ảnh
- [ ] GĐ4: đối chiếu nhãn AI; sửa nhận diện; hàng đợi mã vạch
- [ ] GĐ5: export trước, import sau; file mẫu
- [ ] GĐ6: API user, API duyệt, thông báo, màn hình mobile
- [ ] GĐ7–8: giao diện, test, tài liệu

Nếu cần ra sớm: GĐ 0–3 trước, vì đã đủ để quản trị dữ liệu và xử lý rủi ro dị ứng. FM-05, FM-06 làm sau.

---

## 10. Kiểm thử

| Nhóm | Trường hợp |
|---|---|
| Phân quyền | USER gọi `/api/admin/**` → 403 |
| Món | Từng ràng buộc; tính khẩu phần; sai `version` → 409; không thao tác được món riêng |
| Ẩn | Mất khỏi tìm kiếm, nhận diện, gợi ý; log cũ vẫn đọc được; class được gỡ |
| Dị ứng | Tắt nguyên liệu đang dùng → 409; thêm nguyên liệu dị ứng → món bị loại khỏi gợi ý của user liên quan |
| Công thức | `MANUAL` giữ số; `RECIPE` tính đúng; thiếu khối lượng → 400 |
| AI class | Chuyển class giữa 2 món; đổi tên món vẫn nhận diện đúng |
| Mã vạch | Không tìm thấy → cache **được lưu**; timeout → không lưu; món đã ẩn không bị tạo lại |
| CSV | File mẫu round-trip không đổi dữ liệu; 1 dòng lỗi → không ghi; tiếng Việt; ô bắt đầu `=` |
| Đề xuất | Không đề xuất món người khác; 2 admin duyệt cùng lúc chỉ ra 1 món; xóa tài khoản không mất món đã công khai |

Test mã vạch phải gọi qua bean Spring thật với PostgreSQL (Testcontainers). Unit test dùng mock repository sẽ không bắt được lỗi rollback B1.

---

## 11. Triển khai

1. Backup database.
2. Đối chiếu nhãn `ai_food_classes` với AI service.
3. Deploy backend (`V4` tự chạy).
4. Kiểm tra app mobile hiển thị đúng khi `verified = false` và xử lý được `BARCODE_LOOKUP_UNAVAILABLE`.
5. Deploy admin web.
6. Chạy đợt rà soát dữ liệu: dị ứng (110 món) → ảnh (167 món) → kiểm tra lại giá.

Lưu ý: `V4` đổi `is_verified` của dữ liệu cũ. Nếu cần quay lại phải khôi phục từ backup.

---

## 12. Tiêu chí hoàn thành

- [ ] B1–B7 đã sửa hoặc có cơ chế xử lý, kèm test
- [ ] Admin thực hiện được FM-01 đến FM-06 trên giao diện
- [ ] Không thao tác nào làm tắt cảnh báo dị ứng mà không có xác nhận hoặc bị chặn
- [ ] Mọi thao tác ghi có audit log
- [ ] `./gradlew build` xanh, Swagger cập nhật

---

## 13. Điểm cần bạn chốt

| # | Câu hỏi | Mặc định trong kế hoạch |
|---|---|---|
| 1 | AI service trả nhãn dạng gì? Có trả class id không? | Chỉ trả nhãn (theo DTO hiện tại) |
| 2 | Món OFF đã rà soát có đưa vào gợi ý thực đơn? | Không |
| 3 | Người đề xuất có được ghi công hoặc thưởng điểm? | Không |
| 4 | Món user/OFF chưa rà soát có cần nhãn trên app? | Có, "Chưa kiểm duyệt" |
| 5 | Ai chịu trách nhiệm xác nhận dữ liệu dị ứng? | Admin; nên có người hiểu dinh dưỡng |
