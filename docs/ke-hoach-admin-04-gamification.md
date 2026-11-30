# Kế hoạch triển khai Admin Panel – 04. Gamification

> Repo: `tranductrung04/kallo-backend` · nhánh `feat/admin` · đối chiếu tại commit `bf29f04` · ngày lập: 30/11/2026
> Phụ thuộc kế hoạch 01: bảng `admin_audit_logs` (migration `V3`), `AdminAuditService`, `ActiveAdminAuthorizationManager`.
> Phụ thuộc kế hoạch 02/03: khóa lạc quan `version` + mã lỗi `VERSION_CONFLICT` (đã có trong `ErrorCode`, `GlobalExceptionHandler` đã ánh xạ `ObjectOptimisticLockingFailureException`), cột `target_key` của audit (migration `V5`). Migration mới của kế hoạch này là **`V6`** (hiện đã có `V1`–`V5`).
>
> **Cách lập tài liệu:** đọc code, SQL và tài liệu trong repo (clone nhánh `feat/admin`). **Chưa chạy** build, test hay migration trên PostgreSQL. Số liệu seed ở mục 2.1 đếm từ `V2__data.sql`. Chỗ nào chưa kiểm chứng được bằng cách chạy thật thì ghi "cần xác nhận". Các giá trị trong JSON ví dụ là minh họa, không phải số liệu thật.
>
> **Ký hiệu trong danh sách yêu cầu:** tôi hiểu ✅ = đã có nền trong code nhưng cần hoàn thiện, 🟡 = ưu tiên trung bình, 🔴 = ưu tiên/rủi ro cao. Nếu bạn dùng nghĩa khác, xem mục 13 câu 1 (chỉ ảnh hưởng thứ tự làm, không ảnh hưởng thiết kế).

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

| Mã | Chức năng | Mức | Use case (cho biểu đồ) |
|---|---|---|---|
| GM-01 | Quản lý huy hiệu và thử thách (xem, tạo, sửa, bật/tắt `active`) | ✅ | View Badges, Create Badge, Update Badge, Activate/Deactivate Badge, View Challenges, Create Challenge, Update Challenge, Activate/Deactivate Challenge |
| GM-02 | Thống kê: người tham gia, tỷ lệ hoàn thành, người nhận huy hiệu | 🟡 | View Gamification Overview, View Badge Statistics, View Badge Recipients, View Challenge Statistics, View Challenge Participants |
| GM-03 | Điều chỉnh điểm/streak thủ công, bắt buộc ghi lý do | 🔴 | View User Game State, View Point Ledger, Adjust Points, Preview Streak Adjustment, Grant/Revoke Streak Days, Clear Streak Overrides, View Adjustment History |

**GM-01 đã có một phần trong code** (`AdminBadgeController`, `AdminChallengeController` và hai service tương ứng: danh sách, tạo, sửa, cờ `active` nằm trong body PUT, thử thách bị khóa `metric`/`targetValue` khi đã có người tham gia). Việc còn lại là **hoàn thiện**, không làm mới: audit, khóa dữ liệu, khóa lạc quan, bật/tắt đúng ngữ nghĩa, lọc và chi tiết (mục 2.3).

**GM-02 và GM-03 chưa có gì.** GM-03 còn vướng hai ràng buộc kỹ thuật của hệ thống hiện tại (điểm không thể âm, streak bị tính lại đè lên), xem 2.2 và 2.3.

**Ngoài phạm vi:**

- Xóa cứng huy hiệu hoặc thử thách.
- Thu hồi huy hiệu đã cấp; cấp huy hiệu thủ công cho từng người (xem mục 13 câu 9).
- Sửa trạng thái hoặc tiến độ `user_challenges` thủ công.
- Cấu hình `app.game.*` (`DailyGoal`, `windowDays`, bảng xếp hạng).
- Nối tín hiệu "đạt mục tiêu cân nặng" để huy hiệu `WEIGHT_GOAL_REACHED` thật sự được cấp (kế hoạch riêng, xem G3 và mục 13 câu 10).
- Backfill huy hiệu hàng loạt cho người dùng cũ (hiện cấp "lười", xem 2.2).
- Quản lý bạn bè, đặt lại bảng xếp hạng.
- Xuất CSV (xem mục 13 câu 14).

---

## 2. Hiện trạng

### 2.1. Dữ liệu seed

Đếm từ `V2__data.sql`:

| Chỉ số | Giá trị |
|---|---|
| Huy hiệu (`badges`) | 8: `FIRST_LOG`, `STREAK_7`, `STREAK_30`, `STREAK_100`, `FIRST_FRIEND`, `CHALLENGER_1`, `CHALLENGER_5`, `WEIGHT_GOAL_REACHED` |
| Đang bật | 7; riêng `WEIGHT_GOAL_REACHED` seed với `active = FALSE` |
| Điểm thưởng | 10, 20, 50, 150, 10, 20, 60, 100 |
| `rule_type` đang dùng | `FIRST_LOG`, `STREAK_DAYS` (×3), `FRIENDS_COUNT`, `CHALLENGES_COMPLETED` (×2), `WEIGHT_GOAL_REACHED` (`threshold = NULL`) |
| `sort_order` | 1–8, không trùng |
| Thử thách (`challenges`) | **0** (không có `INSERT INTO challenges` trong `V2`; tài liệu `IMPLEMENT_MODULE_GAME.md` nói thử thách thật tạo qua admin API, dữ liệu mẫu chỉ ở profile `dev`) |

### 2.2. Cách hệ thống đang dùng GAME

Đây là các ràng buộc mà admin panel phải tôn trọng.

**Huy hiệu**

| Nơi dùng | Hành vi | Hệ quả cho admin |
|---|---|---|
| `BadgeServiceImpl.evaluate` | Chỉ xét huy hiệu `active` mà người dùng **chưa có** (`findActiveByRuleTypeIn`). Chỉ chạy khi có sự kiện: `StreakServiceImpl.recompute` (`STREAK_DAYS`, `FIRST_LOG`), kết bạn (`FRIENDS_COUNT`), hoàn thành thử thách (`CHALLENGES_COMPLETED`) | Huy hiệu mới tạo hoặc mới bật được cấp **lười**: người dùng chỉ nhận ở lần có sự kiện kế tiếp, không có backfill |
| `BadgeServiceImpl.grantNew` | `insertIfAbsent` (idempotent), rồi `PointService.award(BADGE, badge.id, badge.points)`, publish `BadgeEarnedEvent` | Đổi `points` chỉ ảnh hưởng lần cấp sau, không hồi tố |
| `BadgeServiceImpl.list(userId)` | Chỉ trả huy hiệu `active` | Tắt một huy hiệu làm nó **biến mất khỏi danh sách của cả người đã nhận** (lỗi G6) |
| `BadgeServiceImpl.grant(userId, badgeId)` | Trả `false` nếu huy hiệu không `active`; thử thách dùng hàm này để trao huy hiệu | Tắt huy hiệu đang gắn thử thách làm người hoàn thành nhận điểm nhưng không nhận huy hiệu (lỗi G7) |
| `user_badges.badge_id`, `challenges.badge_id` | FK không `ON DELETE` | Xóa cứng bị DB chặn, phù hợp quyết định chỉ ẩn |

Bảng "loại quy tắc → ai cấp" (đọc từ `BadgeRule` và `BadgeServiceImpl.context`):

| `ruleType` | `threshold` | Điều kiện | Kích hoạt đánh giá bởi | Trạng thái |
|---|---|---|---|---|
| `STREAK_DAYS` | bắt buộc ≥ 1 | `longestStreak ≥ threshold` | `StreakServiceImpl.recompute` | Hoạt động |
| `FIRST_LOG` | phải là 1 | `firstLog` và `1 ≥ threshold` | `recompute` | Hoạt động (chỉ khi `threshold ≤ 1`, lỗi G4) |
| `FRIENDS_COUNT` | bắt buộc ≥ 1 | số bạn đã chấp nhận `≥ threshold` | `FriendBadgeEventListener` | Hoạt động |
| `CHALLENGES_COMPLETED` | bắt buộc ≥ 1 | số thử thách `COMPLETED ≥ threshold` | `ChallengeServiceImpl.refresh` | Hoạt động |
| `WEIGHT_GOAL_REACHED` | nên `NULL` | `context.weightGoalReached()` | **không có** | **Không bao giờ được cấp**: `BadgeServiceImpl.context()` truyền cố định `false` (lỗi G3) |
| `CHALLENGE` | nên `NULL` | không có `BadgeRule` | `ChallengeServiceImpl.refresh` gọi `badges.grant(...)` khi hoàn thành thử thách gắn huy hiệu | Hoạt động, chỉ cấp qua thử thách |

**Thử thách**

| Nơi dùng | Hành vi | Hệ quả cho admin |
|---|---|---|
| `ChallengeServiceImpl.join` | Cần `active` và ngày hiện tại (theo múi giờ người dùng) trong `[startDate, endDate]` | Tắt thử thách chặn người mới tham gia |
| `list` / `get` | `list` dùng `findActive()` (chỉ `active = true`); `get` trả `NOT_FOUND` nếu thử thách không `active`, **kể cả với người đã tham gia** | Tắt thử thách ẩn nó khỏi người đang tham gia (lỗi G8) |
| `ChallengeServiceImpl.refresh` | Dùng `findActiveForDate`: **không lọc `c.active`**. Tính tiến độ từ `DailyProgressProvider` trong `[max(startDate, joinedLocalDate), min(endDate, hôm nay)]`; đạt mục tiêu thì `completeIfActive` (nguyên tử), `award(CHALLENGE, challenge.id, pointsReward)`, `badges.grant`, `evaluate(CHALLENGES_COMPLETED)` | Thử thách đã tắt vẫn chấm tiến độ và có thể trao thưởng âm thầm (lỗi G8) |
| `ChallengeExpiryJob` (mỗi giờ, UTC) + `ChallengeExpiryProcessor` | Sau `endDate` cộng thời gian ân hạn `app.game.challenge.expiry-grace`, refresh lần cuối rồi chuyển `ACTIVE` thành `EXPIRED` | Giữa `endDate` và lúc chốt, người tham gia vẫn là `ACTIVE`: thống kê phải tách trạng thái "chờ chốt" |
| `AdminChallengeServiceImpl.update` | Khóa `metric` và `targetValue` khi `existsByChallengeId` (`CHALLENGE_LOCKED`) | Đã có, giữ nguyên |
| `user_challenges.progress` | Giá trị lưu ở lần `refresh` gần nhất | Thống kê tiến độ là "tại lần cập nhật gần nhất", có thể trễ |

**Điểm** (`point_transactions`)

| Nơi dùng | Hành vi | Hệ quả cho admin |
|---|---|---|
| Schema | Sổ cái: `points INTEGER CHECK (points > 0)`, `UNIQUE (user_id, source_type, source_id)`, không có bảng số dư. `PointSource` chỉ có `BADGE`, `CHALLENGE` | **Không thể ghi điểm âm**; muốn trừ điểm phải đổi `CHECK` (lỗi G14) |
| `PointServiceImpl.award` | Từ chối `points ≤ 0`, `insertIfAbsent`, báo bảng xếp hạng sau commit | Giữ nguyên, thêm hàm riêng cho điều chỉnh, không nới `award` |
| `LeaderboardServiceImpl.values` | Nơi **duy nhất** đọc tổng điểm (`sumPoints`), cộng điểm trong **tuần hiện tại** (từ thứ Hai theo `app.game.leaderboard.zone`) | Người dùng chỉ thấy điểm tuần, và chỉ bạn bè thấy khi bật `share_points`. Điều chỉnh có hiệu lực trong tuần chứa `occurred_at` |

**Streak** (`streaks`)

| Nơi dùng | Hành vi | Hệ quả cho admin |
|---|---|---|
| Schema | `CHECK (current_streak >= 0 AND longest_streak >= current_streak)` | Mọi cập nhật trực tiếp phải giữ ràng buộc này |
| `StreakServiceImpl.recompute` | Dựng `metDates` từ `DailyProgress` trong cửa sổ `app.game.streak.window-days` (mặc định và tối đa 400 ngày), gọi `StreakCalculator.calculate(metDates, today, storedLongest)`, rồi `upsert` **ghi đè** `current_streak`, `longest_streak`, `last_completed_date`. `longest = max(longest đã lưu, longest tính từ cửa sổ)`. Sau đó `badges.evaluate(STREAK_DAYS, FIRST_LOG)` | Sửa trực tiếp bảng `streaks` sẽ bị **ghi đè** ở lần recompute kế tiếp |
| Nơi gọi `recompute` | `GameEventListener` (mỗi khi dữ liệu ngày thay đổi, bất đồng bộ), `StreakMaintenanceJob.recomputeActiveStreaks` (03:30 giờ VN, chỉ người có `current_streak > 0`) | Cần đưa điều chỉnh vào **đầu vào** của `recompute` (quyết định D6) |
| `StreakMaintenanceJob.resetExpiredStreaks` (mỗi giờ) | `current_streak = 0` nếu `last_completed_date` trước hôm qua theo giờ địa phương của người dùng | Điều chỉnh phải đặt `last_completed_date` đúng, nếu không bị đưa về 0 sau tối đa 1 giờ |
| `findByUserIdForUpdate` | Khóa bi quan hàng `streaks` trong `recompute` | Dùng chung cơ chế khóa để không tranh chấp với recompute bất đồng bộ |

### 2.3. Lỗi và thiếu sót phát hiện khi đọc code

| # | Mức | Vấn đề | Hướng xử lý |
|---|---|---|---|
| G1 | **Cao** | `AdminBadgeServiceImpl` và `AdminChallengeServiceImpl` không nhận `actorId`, không ghi `admin_audit_logs` (cũng không gọi `GameAuditLogger`). `AdminAction` không có giá trị nào cho GAME. Không biết ai tạo/sửa/tắt | Thêm actor và audit cho mọi thao tác ghi (mục 6.4) |
| G2 | **Cao** | `UpdateBadgeRequest` cho sửa tự do `code`, `ruleType`, `threshold` kể cả khi đã có người nhận. Đổi `ruleType`/`threshold` làm danh sách người đã nhận không còn khớp quy tắc; đổi `code` làm lệch client | `code` bất biến; khóa `ruleType`/`threshold` khi `user_badges` đã có dòng (giống `CHALLENGE_LOCKED`) |
| G3 | **Cao** | `WEIGHT_GOAL_REACHED` không bao giờ được cấp (`weightGoalReached` cố định `false`, không có trigger). `CHALLENGE` không có `BadgeRule`. Admin có thể tạo/bật mà tưởng sẽ chạy | API trả cờ `ruleSupported`; chặn tạo/bật `WEIGHT_GOAL_REACHED` bằng `BADGE_RULE_NOT_SUPPORTED` cho đến khi có kế hoạch nối tín hiệu |
| G4 | Trung bình | `FirstLogRule` chỉ thỏa khi `1 ≥ threshold`, nhưng `validate()` cho `threshold` bất kỳ > 0: admin nhập 5 thì huy hiệu không bao giờ được cấp | Ép `threshold = 1` cho `FIRST_LOG` (cả API lẫn `CHECK`) |
| G5 | Trung bình | Trùng `code` (UNIQUE) bị `catch (DataIntegrityViolationException)` đổi thành `VALIDATION_ERROR` (HTTP 400), trong khi `docs/api-specs/game.yaml` khai báo 409 cho `POST /api/admin/badges` (cần test xác nhận hành vi thực) | Kiểm tra trước, trả `BADGE_CODE_EXISTS` (409); bắt thêm ở `GlobalExceptionHandler` cho trường hợp đua |
| G6 | Trung bình | `BadgeServiceImpl.list` chỉ trả huy hiệu `active`: tắt huy hiệu làm người đã nhận mất nó khỏi danh sách của mình (điểm đã cộng vẫn giữ) | Danh sách người dùng gồm huy hiệu `active` **và** huy hiệu người đó đã nhận, dù đã tắt (hình dạng response không đổi) |
| G7 | Trung bình | Tắt huy hiệu đang gắn thử thách còn hiệu lực: `grant` trả `false` âm thầm, người hoàn thành nhận điểm nhưng không có huy hiệu | Chặn bằng `BADGE_LINKED_TO_ACTIVE_CHALLENGE` (kèm danh sách thử thách) |
| G8 | Trung bình | Tắt thử thách không nhất quán: ẩn và `404` với người đã tham gia, nhưng `refresh` vẫn chấm tiến độ và trao thưởng | Thống nhất ngữ nghĩa (D5): người đã tham gia vẫn xem, tiến hành và hoàn thành |
| G9 | Trung bình | Sau khi có người tham gia, vẫn đổi được `startDate`, `endDate` (rút `endDate` về trước hôm nay làm hết hạn sớm), `pointsReward`, `badgeId`; tạo được thử thách có `endDate` trong quá khứ; `targetValue` cho `*_DAYS` có thể lớn hơn số ngày của thử thách (không thể đạt) | Quy tắc ở D4 và mục 5.2 |
| G10 | Trung bình | `badges` và `challenges` không có `version`: hai admin sửa cùng dòng thì người lưu sau ghi đè | Cột `version` + `@Version`, `VERSION_CONFLICT` (D14) |
| G11 | Thấp | `GET` danh sách không phân trang, không lọc, không đếm; không có `GET /{id}`; response không có `createdAt`/`updatedAt`; controller chưa có `@Tag`/`@Operation`; `AdminChallengeResponse` dùng `target` còn request dùng `targetValue` | Bổ sung (mục 5); giữ `target` để không vỡ tương thích |
| G12 | Thấp | `badges.code` và `threshold` không có `CHECK`; `rule_type` không có `CHECK` ở DB | Thêm ở `V6` (mục 4) |
| G13 | Thấp | Thiếu index cho thống kê: `user_badges` không có index theo `badge_id`; `point_transactions` không có index theo `(source_type, source_id)` (unique hiện có bắt đầu bằng `user_id`) | Thêm ở `V6` |
| G14 | **Cao** (với GM-03) | Điểm âm bị `CHECK (points > 0)` chặn; streak bị `recompute` ghi đè (2.2) | `V6` nới `CHECK` có điều kiện; thêm bảng ghi đè streak (D6, D7) |

**Lưu ý về test hiện có:** `AdminChallengeServiceImplTest` tạo `new AdminChallengeServiceImpl(challenges, badges, participations)`. Thêm tham số vào constructor (audit, clock, ...) sẽ làm test này biên dịch lỗi, cần cập nhật cùng lúc (mục 7).

---

## 3. Quyết định thiết kế

| # | Quyết định | Lý do |
|---|---|---|
| D1 | **Không xóa cứng.** Chỉ ẩn bằng `active` | `user_badges`, `challenges.badge_id`, `user_challenges` tham chiếu tới hai bảng này |
| D2 | `badges.code` **bất biến** sau khi tạo, định dạng `UPPER_SNAKE` (`^[A-Z][A-Z0-9_]{1,49}$`) | Client và thống kê tham chiếu theo mã; mã seed đều thỏa |
| D3 | Khi huy hiệu đã có người nhận: **khóa `ruleType`, `threshold`**; vẫn sửa được `name`, `description`, `iconKey`, `sortOrder`, `points` (`points` chỉ áp dụng cho lần cấp sau) | Giữ danh sách người đã nhận khớp quy tắc; điểm đã cộng là lịch sử |
| D4 | Thử thách đã có người tham gia: khóa `metric`, `targetValue` (đã có); **không dời `startDate` sang sau ngày tham gia sớm nhất**; **không rút `endDate` về trước hôm nay** (kết thúc sớm = đặt `endDate` = hôm nay). `pointsReward`, `badgeId` đổi được, chỉ áp dụng cho người hoàn thành sau | Tránh làm hết hạn/mất tiến độ người đang chơi |
| D5 | **Ngữ nghĩa `active`:** huy hiệu tắt = ngừng cấp mới và ẩn khỏi người chưa nhận, người đã nhận vẫn thấy (vá G6). Thử thách tắt = không cho tham gia mới và ẩn khỏi danh sách khám phá, người đã tham gia vẫn xem, tiến hành và hoàn thành (vá G8) | An toàn cho người dùng; giống cách tắt danh mục ở kế hoạch 03. Chờ chốt ở mục 13 câu 3 |
| D6 | **Streak thủ công = ghi đè theo ngày** (`streak_day_overrides`, loại `GRANT`/`REVOKE`) đưa vào đầu vào của `recompute`. **Không** sửa trực tiếp bảng `streaks` | `recompute` ghi đè `current_streak`, nên mọi sửa trực tiếp sẽ mất; ghi đè theo ngày tồn tại qua mọi lần tính lại |
| D7 | **Điểm thủ công = dòng sổ cái mới** (`source_type = ADMIN_ADJUSTMENT`, `source_id` = id điều chỉnh), có thể âm. Không sửa hay xóa dòng cũ | Đúng mô hình sổ cái hiện tại; `UNIQUE` và idempotency dùng lại được |
| D8 | Mọi điều chỉnh bắt buộc `reason` (5–500 ký tự) và `clientRequestId` (UUID, idempotent). Ghi `game_adjustments` + `admin_audit_logs` + thay đổi dữ liệu trong **cùng một transaction** | 🔴: không có điều chỉnh nào không có dấu vết, bấm đúp không cộng hai lần |
| D9 | Giới hạn: `1 ≤ abs(delta) ≤ 1000` điểm/lần (cấu hình `app.game.admin.max-points-adjustment`); tổng điểm không xuống dưới 0; streak tối đa 31 ngày/lần, nằm trong cửa sổ, không ở tương lai, không trước ngày tạo tài khoản | Chặn lỗi gõ nhầm và lạm dụng |
| D10 | Điều chỉnh **không** tự thu hồi huy hiệu hay điểm đã cấp trước đó. Có thể làm phát sinh cấp huy hiệu mới (do `recompute`), response nêu rõ | Hệ thống chưa có cơ chế thu hồi; thu hồi là quyết định riêng |
| D11 | Chặn admin điều chỉnh cho **chính mình** (`403 SELF_ADJUSTMENT_NOT_ALLOWED`) | Kiểm soát nội bộ cơ bản cho thao tác 🔴 |
| D12 | Thống kê tính trực tiếp bằng truy vấn tổng hợp từ DB, chuỗi theo ngày dùng múi giờ `Asia/Ho_Chi_Minh` (như `AdminAuditService`). Không tạo bảng thống kê riêng | Dữ liệu nhỏ, đã có index; tránh đồng bộ hai nguồn |
| D13 | Thống kê chỉ trả số lượng tổng hợp. Danh sách người nhận/tham gia phân trang, trả `id`, `displayName`, `email` (như `AdminUserListItem`), không trả dữ liệu sức khỏe | Dữ liệu cá nhân tối thiểu; admin vốn đã xem được email ở module người dùng |
| D14 | Khóa lạc quan: `version` trên `badges`, `challenges`; bắt buộc ở PUT, `activate`, `deactivate`; sai thì `VERSION_CONFLICT` | Hai admin sửa cùng dòng (G10) |
| D15 | Không đổi hình dạng response công khai `/api/badges`, `/api/challenges`, `/api/streak`, `/api/leaderboard/friends` | Giữ tương thích mobile |
| D16 | Mã mới đặt trong package `game` hiện có (`controller/game`, `service/game`) | Cổng JaCoCo `gameJacocoTestCoverageVerification` (≥ 60% dòng) chỉ quét `service/game/**`, nên test cho phần mới được ép chạy |
| D17 | Hai `GET` danh sách hiện trả mảng sẽ đổi sang `PageResponse` | Thử thách tăng theo thời gian. Đây là thay đổi hợp đồng của endpoint admin hiện có, mục 13 câu 5 |

---

## 4. Cơ sở dữ liệu

Migration mới: `V6__admin_gamification.sql`. Chủ yếu thêm cột, ràng buộc, bảng và index. Điểm duy nhất **thay thế** ràng buộc hiện có là `CHECK (points > 0)` của `point_transactions`.

```sql
-- ========== GM-01: badges ==========
ALTER TABLE badges
    ADD COLUMN version INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_badges_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,49}$'),
    ADD CONSTRAINT chk_badges_rule_type
        CHECK (rule_type IN ('STREAK_DAYS', 'FIRST_LOG', 'FRIENDS_COUNT',
                             'CHALLENGES_COMPLETED', 'WEIGHT_GOAL_REACHED', 'CHALLENGE')),
    ADD CONSTRAINT chk_badges_threshold
        CHECK (   (rule_type IN ('STREAK_DAYS', 'FRIENDS_COUNT', 'CHALLENGES_COMPLETED')
                   AND threshold IS NOT NULL AND threshold > 0)
               OR (rule_type = 'FIRST_LOG' AND threshold = 1)
               OR (rule_type IN ('WEIGHT_GOAL_REACHED', 'CHALLENGE') AND threshold IS NULL));

-- ========== GM-01: challenges ==========
ALTER TABLE challenges
    ADD COLUMN version INTEGER NOT NULL DEFAULT 0;

-- ========== GM-02: index cho thống kê ==========
CREATE INDEX idx_user_badges_badge
    ON user_badges (badge_id, earned_at DESC);
CREATE INDEX idx_user_challenges_challenge_status
    ON user_challenges (challenge_id, status);
CREATE INDEX idx_point_transactions_source
    ON point_transactions (source_type, source_id);

-- ========== GM-03: cho phép điểm âm, chỉ với ADMIN_ADJUSTMENT ==========
-- CHECK gốc được đặt tên tự động trong V1, nên tìm theo định nghĩa thay vì đoán tên.
DO $$
DECLARE c TEXT;
BEGIN
    FOR c IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'point_transactions'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%points > 0%'
    LOOP
        EXECUTE format('ALTER TABLE point_transactions DROP CONSTRAINT %I', c);
    END LOOP;
END $$;

ALTER TABLE point_transactions
    ADD CONSTRAINT chk_point_transactions_points
        CHECK (points <> 0 AND (points > 0 OR source_type = 'ADMIN_ADJUSTMENT'));

-- ========== GM-03: lịch sử điều chỉnh ==========
CREATE TABLE game_adjustments (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id           UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    actor_id          UUID         NOT NULL,
    kind              VARCHAR(20)  NOT NULL,
    points_delta      INTEGER,
    date_from         DATE,
    date_to           DATE,
    reset_longest     BOOLEAN      NOT NULL DEFAULT FALSE,
    reason            VARCHAR(500) NOT NULL,
    client_request_id UUID         NOT NULL,
    request_hash      VARCHAR(64)  NOT NULL,
    before_state      JSONB        NOT NULL,
    after_state       JSONB        NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_game_adjustments_kind
        CHECK (kind IN ('POINTS', 'STREAK_GRANT', 'STREAK_REVOKE', 'STREAK_CLEAR')),
    CONSTRAINT chk_game_adjustments_shape
        CHECK (   (kind = 'POINTS' AND points_delta IS NOT NULL AND points_delta <> 0
                   AND date_from IS NULL AND date_to IS NULL)
               OR (kind <> 'POINTS' AND points_delta IS NULL
                   AND date_from IS NOT NULL AND date_to IS NOT NULL AND date_to >= date_from)),
    CONSTRAINT chk_game_adjustments_reason
        CHECK (char_length(btrim(reason)) >= 5),
    CONSTRAINT uq_game_adjustments_request UNIQUE (actor_id, client_request_id)
);
CREATE INDEX idx_game_adjustments_user ON game_adjustments (user_id, created_at DESC);

-- ========== GM-03: ghi đè streak theo ngày ==========
CREATE TABLE streak_day_overrides (
    user_id       UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    local_date    DATE        NOT NULL,
    kind          VARCHAR(10) NOT NULL CHECK (kind IN ('GRANT', 'REVOKE')),
    adjustment_id UUID        NOT NULL REFERENCES game_adjustments (id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, local_date)
);
```

**Ghi chú**

- **Seed thỏa mọi `CHECK` mới:** 8 mã huy hiệu viết hoa, dài ≤ 50 ký tự; `FIRST_LOG` có `threshold = 1`; `STREAK_DAYS` 7/30/100, `FRIENDS_COUNT` 1, `CHALLENGES_COMPLETED` 1 và 5; `WEIGHT_GOAL_REACHED` có `threshold = NULL`. DB thật có huy hiệu do admin tạo tay có thể không thỏa, nên chạy các truy vấn kiểm tra ở mục 11 trước.
- **Cột `request_hash` của `game_adjustments`:** là SHA-256 của nội dung yêu cầu đã chuẩn hóa (loại, `delta` hoặc `from`/`to`/`op`, `reason`). Dùng để phân biệt "gửi lại đúng yêu cầu" (trả lại kết quả cũ) với "dùng lại `clientRequestId` cho yêu cầu khác" (`409 IDEMPOTENCY_KEY_REUSED`).
- **`game_adjustments` có FK `ON DELETE CASCADE` tới `users`** giống các bảng GAME khác (khi người dùng xóa tài khoản, dữ liệu game đi theo). Vết kiểm toán không mất vì `admin_audit_logs` không có FK tới `users` và là bất biến (trigger ở `V3`). Vì thế **không** đặt trigger bất biến lên `game_adjustments` (trigger chặn `DELETE` sẽ làm vỡ việc xóa người dùng). Hãy chỉ ghi vào bảng này, không có API sửa hay xóa.
- **`target_type`** của audit (`VARCHAR(30)`): `BADGE`, `CHALLENGE`, `USER`. Không cần đổi bảng `admin_audit_logs`.
- Entity cần thêm: `@Version Integer version` cho `Badge` và `Challenge`; entity mới `GameAdjustment` và `StreakDayOverride` (khóa tổng hợp `user_id` + `local_date`); thêm `ADMIN_ADJUSTMENT` vào enum `PointSource`. Cấu hình `ddl-auto: validate` sẽ báo lỗi nếu lệch cột.
- Ba index mới chạy trong transaction của Flyway. Với `point_transactions` lớn, tách `idx_point_transactions_source` ra migration riêng chạy `CREATE INDEX CONCURRENTLY` (Flyway `executeInTransaction=false`).
- `idx_user_challenges_challenge_status` làm index cũ `idx_user_challenges_challenge (challenge_id)` thừa; để nguyên, bỏ ở lần dọn dẹp sau.

---

## 5. Đặc tả API

Tiền tố `/api/admin/**` đã được `SecurityConfig` bảo vệ bằng `ADMIN` + email đã xác minh + `ActiveAdminAuthorizationManager`, và `RateLimitFilter` áp dụng bucket `admin-write` (mặc định 60/phút) cho thao tác ghi. Không cần sửa cấu hình bảo mật.

Dùng chung `ApiResponse`, `PageResponse` (`page` từ 0, `size` tối đa 100), `CurrentUser.id(authentication)` và `request.getRemoteAddr()` như `AdminActivityTypeController`. Trường `reason` theo mẫu `AdminReasonRequest`, nhưng ở đây **bắt buộc** tùy trường hợp (bảng dưới).

### 5.1. GM-01: Huy hiệu

| Method | Endpoint |
|---|---|
| GET | `/api/admin/badges?q=&active=&ruleType=&includeStats=&sort=&page=&size=` |
| GET | `/api/admin/badges/{id}` (kèm `earnedCount`, thử thách đang gắn) |
| POST | `/api/admin/badges` |
| PUT | `/api/admin/badges/{id}` |
| POST | `/api/admin/badges/{id}/deactivate` |
| POST | `/api/admin/badges/{id}/activate` |

- `q`: tìm trong `code` và `name`, không phân biệt hoa thường, escape ký tự `LIKE`.
- `sort`: `sortOrder` (mặc định), `code`, `name`, `points`; thêm `code` làm khóa phụ. Dùng whitelist.
- `includeStats=true` thêm `earnedCount` và `linkedChallengeCount` cho từng dòng (mặc định `false`, vì cần truy vấn đếm).
- Không có `DELETE`.

**Tạo mới**

```json
{
  "code": "STREAK_14",
  "name": "Kiên trì 14 ngày",
  "description": "Hoàn thành mục tiêu 14 ngày liên tiếp",
  "iconKey": "streak-14",
  "ruleType": "STREAK_DAYS",
  "threshold": 14,
  "points": 30,
  "active": true,
  "sortOrder": 9
}
```

**Cập nhật** (`code` lấy từ dữ liệu hiện có, không còn trong body; nếu client vẫn gửi thì bị bỏ qua)

```json
{
  "version": 0,
  "name": "Kiên trì 14 ngày",
  "description": "Hoàn thành mục tiêu 14 ngày liên tiếp",
  "iconKey": "streak-14",
  "ruleType": "STREAK_DAYS",
  "threshold": 14,
  "points": 40,
  "active": true,
  "sortOrder": 9,
  "reason": "Tăng điểm thưởng theo chiến dịch tháng 12"
}
```

**Response**

```json
{
  "id": "6f1c0e52-0000-0000-0000-000000000009",
  "code": "STREAK_14",
  "name": "Kiên trì 14 ngày",
  "description": "Hoàn thành mục tiêu 14 ngày liên tiếp",
  "iconKey": "streak-14",
  "ruleType": "STREAK_DAYS",
  "threshold": 14,
  "points": 40,
  "active": true,
  "sortOrder": 9,
  "ruleSupported": true,
  "locked": false,
  "earnedCount": 0,
  "linkedChallengeCount": 0,
  "version": 1,
  "createdAt": "2026-11-30T03:00:00Z",
  "updatedAt": "2026-11-30T03:05:00Z"
}
```

`locked = true` khi đã có người nhận (khóa `ruleType`, `threshold`). `earnedCount` và `linkedChallengeCount` luôn có ở `GET /{id}`, chỉ có ở danh sách khi `includeStats=true`.

**Quy tắc kiểm tra dữ liệu**

| Trường | Quy tắc |
|---|---|
| `code` | Chỉ khi tạo. `^[A-Z][A-Z0-9_]{1,49}$`, duy nhất → `409 BADGE_CODE_EXISTS` |
| `name` | 2–100 ký tự sau trim, không xuống dòng |
| `description` | 1–500 ký tự |
| `iconKey` | Tối đa 200 ký tự, không ký tự điều khiển |
| `ruleType`, `threshold` | Theo bảng ở 2.2: `STREAK_DAYS`/`FRIENDS_COUNT`/`CHALLENGES_COMPLETED` cần `threshold` 1–10000; `FIRST_LOG` cần đúng 1; `WEIGHT_GOAL_REACHED`/`CHALLENGE` cần `null`. Sai thì `VALIDATION_ERROR` kèm `field` |
| `points` | 0–10000 |
| `sortOrder` | 0–9999; khi tạo mà bỏ trống thì lấy `max(sort_order) + 1` |
| `version` | Bắt buộc khi sửa |
| `reason` | 5–500 ký tự, bắt buộc khi: đổi `ruleType`/`threshold`/`points`, hoặc đổi `active` |

**Quy tắc đổi trạng thái và dữ liệu**

- Tạo hoặc bật `WEIGHT_GOAL_REACHED`: `409 BADGE_RULE_NOT_SUPPORTED` (tạo ở trạng thái tắt thì cho phép).
- Sửa `ruleType` hoặc `threshold` khi `earnedCount > 0`: `409 BADGE_LOCKED`.
- `deactivate` huy hiệu đang gắn thử thách còn hiệu lực (`active = true` và `endDate ≥ hôm nay`): `409 BADGE_LINKED_TO_ACTIVE_CHALLENGE`, chi tiết lỗi liệt kê `id` và `title` thử thách.
- `activate`/`deactivate` khi trạng thái đã đúng: trả 200 không đổi gì, **không ghi audit**.
- PUT không làm đổi dữ liệu nào: trả 200, không ghi audit, không tăng `version`.

### 5.2. GM-01: Thử thách

| Method | Endpoint |
|---|---|
| GET | `/api/admin/challenges?q=&active=&metric=&state=&includeStats=&sort=&page=&size=` |
| GET | `/api/admin/challenges/{id}` |
| POST | `/api/admin/challenges` |
| PUT | `/api/admin/challenges/{id}` |
| POST | `/api/admin/challenges/{id}/deactivate` |
| POST | `/api/admin/challenges/{id}/activate` |

- `state`: `UPCOMING`, `ONGOING`, `ENDED`, tính theo ngày hiện tại múi giờ `Asia/Ho_Chi_Minh` so với `startDate`/`endDate`.
- `sort`: `endDate` (mặc định, giảm dần), `startDate`, `title`, `createdAt`; khóa phụ `id`.
- `includeStats=true` thêm `participantCount` và `completedCount`.

**Tạo mới**

```json
{
  "title": "Uống đủ nước 7 ngày",
  "description": "Đạt mục tiêu nước mỗi ngày trong 7 ngày",
  "metric": "WATER_GOAL_DAYS",
  "targetValue": 7,
  "startDate": "2026-12-01",
  "endDate": "2026-12-14",
  "pointsReward": 50,
  "badgeId": null,
  "active": true
}
```

**Cập nhật**: cùng các trường, thêm `version` và `reason`.

**Response** thêm `state`, `locked` (đã có người tham gia), `version`, `createdAt`, `updatedAt`; giữ `target` (như hiện tại) và thêm `targetValue` cùng giá trị cho khớp request.

**Quy tắc kiểm tra dữ liệu**

| Trường | Quy tắc |
|---|---|
| `title` | 2–150 ký tự sau trim, không xuống dòng |
| `description` | 1–1000 ký tự |
| `metric`, `targetValue` | `*_DAYS`: `1 ≤ targetValue ≤ số ngày của thử thách` (nếu lớn hơn thì không thể đạt); `STEPS_TOTAL`: `1 ≤ targetValue ≤ 10 000 000` |
| `startDate`, `endDate` | `startDate ≤ endDate`; thời lượng ≤ 366 ngày; khi tạo thì `endDate ≥ hôm nay` (giờ VN) |
| `pointsReward` | 0–10000 |
| `badgeId` | `null` hoặc huy hiệu `active` có `ruleType = CHALLENGE` (đã có), không thì `400 INVALID_PARAMETER` |
| `version` | Bắt buộc khi sửa |
| `reason` | 5–500 ký tự, bắt buộc khi sửa `startDate`/`endDate`/`pointsReward`/`badgeId`/`metric`/`targetValue` hoặc đổi `active` |

**Quy tắc khi đã có người tham gia**

- Đổi `metric`/`targetValue`: `409 CHALLENGE_LOCKED` (đã có).
- Dời `startDate` sang sau `joined_local_date` sớm nhất, hoặc rút `endDate` về trước hôm nay: `409 CHALLENGE_DATES_LOCKED`.
- Đổi `pointsReward`/`badgeId`: cho phép, chỉ áp dụng cho người hoàn thành sau; giao diện phải nói rõ.
- `deactivate`/`activate`: trả 200 không đổi nếu đã đúng; không ghi audit.

### 5.3. GM-02: Thống kê

| Method | Endpoint | Ghi chú |
|---|---|---|
| GET | `/api/admin/gamification/overview?days=30` | Tổng quan |
| GET | `/api/admin/badges/{id}/stats?days=30` | Thống kê một huy hiệu |
| GET | `/api/admin/badges/{id}/recipients?q=&from=&to=&page=&size=` | Danh sách người nhận |
| GET | `/api/admin/challenges/{id}/stats?days=30` | Thống kê một thử thách |
| GET | `/api/admin/challenges/{id}/participants?status=&q=&sort=&page=&size=` | Danh sách người tham gia |

- `days`: 1–365, ngoài khoảng đó thì `INVALID_PARAMETER`. `from`/`to` là ngày `yyyy-MM-dd` (giờ VN), `from > to` thì `INVALID_TIME_RANGE` (dùng lại mã đã có).
- `status` của người tham gia: `ACTIVE`, `COMPLETED`, `EXPIRED`, hoặc bỏ trống.
- `sort` người tham gia: `joinedAt` (mặc định, giảm dần), `progress`, `completedAt`; khóa phụ `id`.
- `q` tìm trong `email` và `displayName`, dùng các index trigram sẵn có từ `V3` (`idx_users_email_trgm`, `idx_users_display_name_trgm`).
- Mọi chuỗi theo ngày là danh sách `{ "date": "yyyy-MM-dd", "count": n }` đủ mọi ngày trong khoảng (ngày không có dữ liệu thì `count = 0`).

**Tổng quan**

```json
{
  "asOf": "2026-11-30T03:00:00Z",
  "badges": { "total": 8, "active": 7, "awardedTotal": 1520, "awardedInPeriod": 210 },
  "challenges": { "total": 12, "active": 5, "upcoming": 1, "ongoing": 4, "ended": 7 },
  "participation": {
    "participantUsers": 340,
    "participations": 612,
    "active": 150,
    "completed": 380,
    "expired": 82,
    "pendingExpiry": 4,
    "completionRate": 0.62,
    "finishedCompletionRate": 0.82
  },
  "topBadges": [ { "id": "…", "code": "FIRST_LOG", "name": "Bước đầu tiên", "earnedCount": 900 } ],
  "topChallenges": [ { "id": "…", "title": "Uống đủ nước 7 ngày", "participants": 200, "completionRate": 0.55 } ],
  "badgeAwardsByDay": [ { "date": "2026-11-01", "count": 12 } ]
}
```

**Thống kê thử thách**

```json
{
  "challengeId": "…",
  "asOf": "2026-11-30T03:00:00Z",
  "state": "ONGOING",
  "participants": 200,
  "byStatus": { "ACTIVE": 80, "COMPLETED": 110, "EXPIRED": 10 },
  "pendingExpiry": 0,
  "completionRate": 0.55,
  "finishedCompletionRate": 0.92,
  "avgHoursToComplete": 71.5,
  "activeProgressBuckets": { "0": 10, "1-24": 20, "25-49": 25, "50-74": 15, "75-99": 10 },
  "joinsByDay": [ { "date": "2026-11-24", "count": 30 } ],
  "completionsByDay": [ { "date": "2026-11-25", "count": 8 } ],
  "pointsAwarded": 5500,
  "linkedBadge": { "id": "…", "code": "SPRING_CUP", "holders": 110 }
}
```

**Thống kê huy hiệu**

```json
{
  "badgeId": "…",
  "asOf": "2026-11-30T03:00:00Z",
  "earnedCount": 128,
  "earnedInPeriod": 20,
  "activeUsers": 3050,
  "holderRate": 0.0405,
  "firstEarnedAt": "2026-03-02T01:10:00Z",
  "lastEarnedAt": "2026-11-29T14:22:00Z",
  "pointsAwarded": 2560,
  "earnedByDay": [ { "date": "2026-11-24", "count": 3 } ],
  "linkedChallenges": [ { "id": "…", "title": "…" } ]
}
```

**Định nghĩa chỉ số** (cố định để giao diện và test dùng cùng nghĩa)

| Chỉ số | Công thức | Ghi chú |
|---|---|---|
| `participants` / `participations` | số dòng `user_challenges` | Mỗi người tối đa 1 dòng mỗi thử thách (`uq_user_challenges`) |
| `completionRate` | `COMPLETED / participants` | `0` khi `participants = 0`, không trả `NaN` |
| `finishedCompletionRate` | `COMPLETED / (COMPLETED + EXPIRED)` | Bỏ qua người còn `ACTIVE`; `0` khi mẫu số bằng 0 |
| `pendingExpiry` | `ACTIVE` mà `end_date < hôm nay (giờ VN)` | Đã hết hạn nhưng job chưa chốt (ân hạn) |
| `avgHoursToComplete` | trung bình `completed_at − joined_at` của người `COMPLETED` | `null` khi không có ai hoàn thành |
| `activeProgressBuckets` | phần trăm `LEAST(progress, target) / target` của người `ACTIVE`, chia nhóm | `progress` là giá trị lưu ở lần `refresh` gần nhất, có thể trễ |
| `pointsAwarded` (thử thách) | `SUM(points)` của `point_transactions` có `source_type = 'CHALLENGE'` và `source_id = challenge.id` | Dùng dòng sổ cái thật, không nhân `pointsReward` với số người (vì `pointsReward` có thể đã đổi) |
| `pointsAwarded` (huy hiệu) | như trên với `source_type = 'BADGE'` | Cùng lý do |
| `holders` (huy hiệu gắn thử thách) | số dòng `user_badges` của huy hiệu đó | Gồm cả người nhận huy hiệu theo đường khác (nếu có) |
| `holderRate` | `earnedCount` của người dùng `ACTIVE` / số người dùng `ACTIVE` | Mẫu số là toàn hệ thống; người `DISABLED` không vào mẫu số lẫn tử số |
| `earnedByDay`, `joinsByDay`, `completionsByDay` | nhóm theo `(thời điểm AT TIME ZONE 'Asia/Ho_Chi_Minh')::date` | Dùng `earned_at`, `joined_at`, `completed_at` |

Các truy vấn mẫu (để chọn index, không phải code cuối):

```sql
SELECT status, count(*) FROM user_challenges WHERE challenge_id = :id GROUP BY status;
-- dùng idx_user_challenges_challenge_status

SELECT (earned_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS d, count(*)
FROM user_badges WHERE badge_id = :id AND earned_at >= :from GROUP BY d;
-- dùng idx_user_badges_badge

SELECT COALESCE(SUM(points), 0) FROM point_transactions
WHERE source_type = 'CHALLENGE' AND source_id = :id;
-- dùng idx_point_transactions_source
```

### 5.4. GM-03: Điều chỉnh điểm/streak thủ công

Mọi endpoint nằm dưới `/api/admin/users/{userId}/game`; người dùng không tồn tại thì `404 USER_NOT_FOUND`.

| Method | Endpoint | Ghi chú |
|---|---|---|
| GET | `/api/admin/users/{userId}/game` | Trạng thái game của người dùng |
| GET | `/api/admin/users/{userId}/game/point-transactions?page=&size=` | Sổ cái điểm (mới nhất trước) |
| GET | `/api/admin/users/{userId}/game/adjustments?page=&size=` | Lịch sử điều chỉnh |
| POST | `/api/admin/users/{userId}/game/points-adjustments` | Cộng/trừ điểm |
| POST | `/api/admin/users/{userId}/game/streak-adjustments/preview` | Xem trước, không ghi |
| POST | `/api/admin/users/{userId}/game/streak-adjustments` | Bù/gỡ ngày, xóa ghi đè |

Không có `PUT`/`DELETE`. Muốn hoàn tác một điều chỉnh điểm thì tạo điều chỉnh ngược dấu (kèm lý do). Muốn hoàn tác điều chỉnh streak thì dùng `CLEAR_OVERRIDES`.

**Trạng thái game**

```json
{
  "userId": "…",
  "points": { "allTime": 340, "thisWeek": 60, "weekStart": "2026-11-30", "weekEnd": "2026-12-07" },
  "streak": {
    "current": 5, "longest": 12, "lastCompletedDate": "2026-11-29",
    "todayCompleted": false, "atRisk": true,
    "overrides": [ { "date": "2026-11-27", "kind": "GRANT" } ]
  },
  "badgesEarned": 4,
  "recentAdjustments": [ ]
}
```

`points.allTime` là tổng toàn bộ `point_transactions`; `thisWeek` dùng đúng cách tính của bảng xếp hạng (cùng khoảng tuần), để admin thấy cái người dùng thấy.

**Điều chỉnh điểm**

```json
{
  "clientRequestId": "0d8f7b1e-4f6e-4d3a-9d52-6a0c0a2f1b11",
  "delta": -50,
  "reason": "Sửa điểm cộng nhầm do lỗi đồng bộ ngày 28/11"
}
```

Response `201`:

```json
{
  "adjustmentId": "…",
  "kind": "POINTS",
  "delta": -50,
  "before": { "allTime": 340, "thisWeek": 60 },
  "after":  { "allTime": 290, "thisWeek": 10 },
  "createdAt": "2026-11-30T03:10:00Z"
}
```

**Điều chỉnh streak**

```json
{
  "clientRequestId": "7a1c1e55-2a38-4e0a-8f3b-52f0d8f7c001",
  "op": "GRANT_DAYS",
  "from": "2026-11-25",
  "to": "2026-11-27",
  "resetLongest": false,
  "reason": "Bù 3 ngày do sự cố đồng bộ dữ liệu bữa ăn"
}
```

`op`: `GRANT_DAYS` (tính các ngày là đã hoàn thành), `REVOKE_DAYS` (tính là chưa hoàn thành), `CLEAR_OVERRIDES` (bỏ ghi đè trong khoảng, trở về kết quả tự nhiên). `preview` nhận cùng body (không cần `clientRequestId`, `reason`).

Response `201` (hoặc `200` của `preview`):

```json
{
  "adjustmentId": "…",
  "changed": true,
  "before": { "current": 2, "longest": 12, "lastCompletedDate": "2026-11-29" },
  "after":  { "current": 5, "longest": 12, "lastCompletedDate": "2026-11-29" },
  "badgesGranted": [ { "id": "…", "code": "STREAK_7" } ]
}
```

`badgesGranted` chỉ liệt kê huy hiệu mới được cấp **do lần tính lại này** (`recompute` gọi `badges.evaluate`). `preview` không ghi gì nên không có trường này; thay vào đó trả `badgesWouldBeGranted` (suy ra từ `longest` sau điều chỉnh, chỉ để tham khảo).

**Quy tắc kiểm tra dữ liệu**

| Trường | Quy tắc |
|---|---|
| `clientRequestId` | Bắt buộc (UUID) ở thao tác ghi. Trùng `(actorId, clientRequestId)` và cùng `request_hash` → trả lại kết quả cũ (200, `replayed: true`). Trùng mà khác nội dung → `409 IDEMPOTENCY_KEY_REUSED` |
| `reason` | Bắt buộc, 5–500 ký tự sau trim; không chỉ gồm ký tự trắng hay lặp một ký tự |
| `delta` | Số nguyên, `1 ≤ abs(delta) ≤ app.game.admin.max-points-adjustment` (mặc định 1000) |
| Điểm sau điều chỉnh | `allTime + delta ≥ 0`, nếu không `409 POINTS_WOULD_GO_NEGATIVE` (kèm `allTime` hiện tại) |
| `from`, `to` | `from ≤ to` (`INVALID_TIME_RANGE`), tối đa 31 ngày; `to ≤ hôm nay` theo múi giờ **của người dùng** (`UserDayResolver`); `from ≥ hôm nay − windowDays + 1`; `from ≥` ngày tạo tài khoản (giờ địa phương của người dùng). Sai thì `VALIDATION_ERROR` kèm `field` |
| `resetLongest` | Mặc định `false`. Chỉ hợp lệ với `REVOKE_DAYS` và `CLEAR_OVERRIDES` (xem 6.3) |
| Số ghi đè mỗi người | Tối đa 100 dòng `streak_day_overrides`; vượt thì `VALIDATION_ERROR` (dọn bằng `CLEAR_OVERRIDES`) |
| Người thực hiện | `actorId ≠ userId`, nếu không `403 SELF_ADJUSTMENT_NOT_ALLOWED` |

### 5.5. Mã lỗi mới

| Mã | HTTP |
|---|---|
| `BADGE_NOT_FOUND`, `CHALLENGE_NOT_FOUND` | 404 |
| `BADGE_CODE_EXISTS` | 409 |
| `BADGE_LOCKED`, `BADGE_RULE_NOT_SUPPORTED`, `BADGE_LINKED_TO_ACTIVE_CHALLENGE` | 409 |
| `CHALLENGE_DATES_LOCKED` | 409 |
| `POINTS_WOULD_GO_NEGATIVE`, `IDEMPOTENCY_KEY_REUSED` | 409 |
| `SELF_ADJUSTMENT_NOT_ALLOWED` | 403 |
| `VERSION_CONFLICT`, `CHALLENGE_LOCKED`, `INVALID_TIME_RANGE`, `USER_NOT_FOUND` | dùng lại mã đã có |

`BADGE_NOT_FOUND`/`CHALLENGE_NOT_FOUND` thay cho `NOT_FOUND` chung trong hai service admin (HTTP vẫn là 404, không vỡ hợp đồng).

`GlobalExceptionHandler` cần ánh xạ thêm: `uq_game_adjustments_request` (trường hợp hai yêu cầu cùng `clientRequestId` đua nhau), khóa duy nhất `badges_code_key` (đua khi tạo cùng `code`), và các `chk_badges_*`, `chk_point_transactions_points` thành lỗi nghiệp vụ thay vì 500. Phần ánh xạ ràng buộc theo tên nằm cạnh các nhánh `uq_activity_types_name_vi` hiện có.

---

## 6. Quy tắc nghiệp vụ và an toàn dữ liệu

### 6.1. Huy hiệu và thử thách (GM-01)

| Thay đổi | Ảnh hưởng | Biện pháp |
|---|---|---|
| Tạo/bật huy hiệu `STREAK_DAYS`, `FRIENDS_COUNT`, `CHALLENGES_COMPLETED` | Cấp lười: người đã đủ điều kiện nhận ở lần có sự kiện kế tiếp, không phải ngay | Giao diện ghi chú; backfill hàng loạt ngoài phạm vi |
| Đổi `points` huy hiệu | Chỉ lần cấp sau, điểm đã cộng giữ nguyên | Cảnh báo ở UI, bắt buộc `reason`, audit ghi giá trị cũ/mới |
| Đổi `ruleType`/`threshold` | Khóa khi đã có người nhận (`BADGE_LOCKED`) | Muốn đổi quy tắc thì tạo huy hiệu mới và tắt huy hiệu cũ |
| Tắt huy hiệu | Ngừng cấp mới; người đã nhận vẫn thấy (sau vá G6) | Chặn nếu đang gắn thử thách còn hiệu lực (G7) |
| Tắt thử thách | Ngừng nhận người mới; người tham gia vẫn chơi và hoàn thành (sau vá G8) | UI nói rõ; muốn dừng hẳn thì rút `endDate` về hôm nay |
| Đổi `pointsReward`/`badgeId` thử thách | Người hoàn thành sau nhận mức mới, người đã hoàn thành giữ nguyên | Cảnh báo, audit |
| Rút `endDate` / dời `startDate` | Khóa khi đã có người tham gia nếu làm mất tiến độ (D4) | `CHALLENGE_DATES_LOCKED` |

Vá hành vi công khai (không đổi hình dạng response):

- `BadgeServiceImpl.list`: gồm huy hiệu `active` **cộng** huy hiệu người dùng đã nhận (dù đã tắt).
- `ChallengeServiceImpl.get` và `list` (`joined`/`completed`): không ẩn thử thách đã tắt khi người dùng đã tham gia; `available` vẫn chỉ gồm thử thách `active` chưa tham gia.
- `refresh` giữ nguyên (không lọc `active`), cho khớp ngữ nghĩa D5.

### 6.2. Điểm thủ công (GM-03)

Các bước trong **một** transaction `AdminGameAdjustmentService.adjustPoints`:

1. Kiểm tra `actorId ≠ userId`, người dùng tồn tại, giới hạn `delta`, `reason`.
2. Khóa theo người dùng: `SELECT pg_advisory_xact_lock(hashtextextended('game:points:' || :userId, 0))`. Cần để hai điều chỉnh trừ điểm đồng thời không cùng vượt qua kiểm tra "không âm".
3. Tra `game_adjustments` theo `(actorId, clientRequestId)`: có và cùng `request_hash` thì trả lại kết quả cũ; khác `request_hash` thì `IDEMPOTENCY_KEY_REUSED`.
4. Đọc `before` (`allTime`, `thisWeek`). Nếu `allTime + delta < 0` thì `POINTS_WOULD_GO_NEGATIVE`.
5. Ghi `game_adjustments` (trạng thái trước/sau dạng JSON, `reason`, `actor_id`).
6. `PointService.adjust(userId, adjustmentId, delta)`: `insertIfAbsent` vào `point_transactions` với `source_type = ADMIN_ADJUSTMENT`, `source_id = adjustmentId`, `occurred_at = now()` (không cho lùi ngày).
7. `AdminAuditService.record(actor, GAME_POINTS_ADJUSTED, "USER", userId, null, reason, metadata, ip)`.
8. Sau commit: `LeaderboardChangeNotifier.changed(userId, POINTS)` (như `award`) để bảng xếp hạng đẩy giá trị mới.

Lưu ý riêng:

- `PointService.award` **giữ nguyên** từ chối `points ≤ 0`; điều chỉnh đi qua hàm `adjust` riêng, nên các luồng tự động không thể vô tình ghi điểm âm (và `CHECK` ở DB cũng chỉ cho phép âm với `ADMIN_ADJUSTMENT`).
- **Bảng xếp hạng tuần:** điều chỉnh tính vào tuần chứa `occurred_at`. Trừ điểm kiếm trong tuần trước sẽ chỉ làm giảm tuần này. Tổng tuần có thể âm, nên `LeaderboardServiceImpl.values` cần `Math.max(0, tổng)` cho metric `POINTS` (mục 13 câu 7).
- Chỉ số "tổng điểm" là `SUM` toàn bộ sổ cái, dùng index `idx_point_transactions_user_time`. Thêm truy vấn `sumAllByUser` vào `PointTransactionRepository`.

### 6.3. Streak thủ công (GM-03)

Thay đổi trong `StreakServiceImpl.recompute` (hành vi cũ giữ nguyên khi người dùng không có ghi đè):

```java
// sau khi đã khóa hàng streak (findByUserIdForUpdate) và dựng metDates tự nhiên như hiện tại:
Set<LocalDate> effective = new HashSet<>(natural);
for (StreakDayOverride o : overrides.findInRange(userId, from, today)) {   // đọc SAU khi đã khóa
  if (o.getKind() == GRANT)  effective.add(o.getLocalDate());
  else                       effective.remove(o.getLocalDate());
}
StreakCalculator.Result result = calculator.calculate(effective, today, storedLongest);
```

Tách phần dựng `effective` thành hàm dùng chung cho `recompute` và cho `preview`, để **xem trước và áp dụng cho cùng kết quả**.

Các bước `AdminGameAdjustmentService.adjustStreak` (một transaction):

1. Kiểm tra như 5.4; khóa và idempotency như 6.2 (khóa riêng cho streak: `'game:streak:' || userId`).
2. Chụp `before` bằng `StreakService.get`.
3. Ghi `game_adjustments`, rồi `GRANT_DAYS`/`REVOKE_DAYS` thì upsert các dòng `streak_day_overrides` (thắng sau cùng theo khóa `(user_id, local_date)`), `CLEAR_OVERRIDES` thì xóa các dòng trong khoảng.
4. Gọi `StreakService.recompute(userId)` (tham gia cùng transaction). Hàm này ghi `current_streak`, `longest_streak`, `last_completed_date` và cấp huy hiệu nếu đủ điều kiện.
5. Chụp `after`; nếu tập ngày hiệu lực và kết quả không đổi so với `before` thì **hủy** (rollback điều chỉnh), trả `changed = false`, không ghi audit.
6. `AdminAuditService.record(actor, GAME_STREAK_ADJUSTED, "USER", userId, null, reason, metadata, ip)`.

Điểm cần lưu ý:

- **Vì sao đọc ghi đè sau khi khóa:** `recompute` bất đồng bộ (sự kiện dữ liệu ngày) có thể chạy song song. Hàng `streaks` được khóa bi quan; transaction đến sau chờ rồi mới đọc `streak_day_overrides`, nên thấy các dòng đã commit. Ở mức `READ COMMITTED` mỗi câu lệnh có snapshot mới, đúng yêu cầu.
- **`longest_streak`:** `recompute` lấy `max(đã lưu, tính từ cửa sổ)`, nên `GRANT_DAYS` tự nâng `longest` nếu tạo được chuỗi dài hơn, còn `REVOKE_DAYS` mặc định **không hạ** `longest` (giữ nguyên ý nghĩa "dài nhất từng đạt"). Với `resetLongest = true`, bước 4 gọi biến thể tính lại với `storedLongest = 0` và ghi `longest = tính từ cửa sổ`. Lưu ý: chuỗi dài hơn cửa sổ (400 ngày) sẽ không còn được tính; UI phải cảnh báo.
- **Phối hợp với job:** `resetExpiredCurrentStreaks` dựa vào `last_completed_date`; vì giá trị này lấy từ tập ngày hiệu lực (đã gồm ghi đè) nên nhất quán, không bị đưa về 0 sai. `recomputeActiveStreaks` (đêm) chỉ chạy cho người có `current_streak > 0`; người có ghi đè nhưng `current = 0` sẽ được tính lại ở sự kiện dữ liệu kế tiếp, hành vi này chấp nhận được.
- **Huy hiệu:** `REVOKE_DAYS` không thu hồi huy hiệu `STREAK_*` đã cấp (D10).
- **Preview** là hàm thuần: dùng `natural` (đọc từ `DailyProgressProvider`) cộng ghi đè giả định, gọi `StreakCalculator.calculate`; không ghi bất cứ gì, không khóa.

### 6.4. Audit

| Action | `target_type` | `target_id` | Metadata |
|---|---|---|---|
| `BADGE_CREATED` | `BADGE` | `badges.id` | Giá trị ban đầu |
| `BADGE_UPDATED` | `BADGE` | `badges.id` | Các trường đổi (trước/sau), `reason` |
| `BADGE_STATUS_CHANGED` | `BADGE` | `badges.id` | `active` trước/sau, `reason` |
| `CHALLENGE_CREATED` | `CHALLENGE` | `challenges.id` | Giá trị ban đầu |
| `CHALLENGE_UPDATED` | `CHALLENGE` | `challenges.id` | Các trường đổi (trước/sau), `reason` |
| `CHALLENGE_STATUS_CHANGED` | `CHALLENGE` | `challenges.id` | `active` trước/sau, `participantCount`, `reason` |
| `GAME_POINTS_ADJUSTED` | `USER` | `users.id` | `adjustmentId`, `delta`, `allTime` trước/sau, `reason` |
| `GAME_STREAK_ADJUSTED` | `USER` | `users.id` | `adjustmentId`, `op`, `from`, `to`, `resetLongest`, `current`/`longest` trước/sau, `badgesGranted` |

- Thêm 8 giá trị vào enum `AdminAction` (cột `action` là `VARCHAR(50)`, đủ chỗ).
- Dùng `target_type = USER` cho điều chỉnh để lịch sử hiện ra trong màn hình audit của người dùng (module 01 lọc theo `targetId`).
- Metadata chỉ chứa id, số liệu, ngày; **không** đưa email hay tên người dùng vào metadata.
- Ghi audit trong cùng transaction với thay đổi. Không ghi khi yêu cầu không làm đổi dữ liệu.
- `AdminAuditService.record` đã nhận `reason`; đã cắt `reason` ở 500 ký tự.

### 6.5. Kiểm soát rủi ro cho thao tác 🔴

- Cờ `app.game.admin.adjustments-enabled` (mặc định `false` ở production cho đến khi UAT xong). Khi tắt, các `POST` của 5.4 trả `403` với mã lỗi riêng; các `GET` vẫn dùng được.
- Chặn tự điều chỉnh (D11), giới hạn biên độ (D9), idempotency (D8).
- Theo dõi: số lượng `GAME_POINTS_ADJUSTED` và `GAME_STREAK_ADJUSTED` theo giờ; cảnh báo khi vượt ngưỡng (ví dụ một admin > 20 lần/giờ). Có thể xem bằng `GET /api/admin/audit-logs?action=...`.
- Thông báo cho người dùng (tùy chọn, mặc định tắt): một thông báo `NotificationType.SYSTEM` chung chung, **không nêu lý do nội bộ**. Xem mục 13 câu 8.

---

## 7. Cấu trúc mã nguồn

```
src/main/java/com/healthcare/kallo/
├── controller/game/
│   ├── AdminBadgeController.java                  (sửa: actor, @Tag, GET {id}, activate/deactivate, lọc, PageResponse)
│   ├── AdminChallengeController.java              (sửa: như trên)
│   ├── AdminGameStatsController.java              (mới: overview, stats, recipients, participants)
│   └── AdminGameAdjustmentController.java         (mới: trạng thái, sổ cái, lịch sử, điều chỉnh, preview)
├── service/game/
│   ├── AdminBadgeService.java                     (sửa interface)
│   ├── AdminChallengeService.java                 (sửa interface)
│   ├── impl/AdminBadgeServiceImpl.java            (sửa: audit, khóa, version, mã lỗi riêng)
│   ├── impl/AdminChallengeServiceImpl.java        (sửa: audit, khóa ngày, version)
│   ├── AdminGameStatsService.java                 (mới: truy vấn tổng hợp)
│   ├── AdminGameAdjustmentService.java            (mới: điểm + streak, idempotency, audit)
│   ├── BadgeRuleCatalog.java                      (mới: bảng loại quy tắc, ruleSupported, kiểm threshold)
│   ├── StreakEffectiveDates.java                  (mới: dựng tập ngày hiệu lực, dùng chung recompute/preview)
│   ├── PointService.java                          (sửa: + adjust)
│   ├── impl/PointServiceImpl.java                 (sửa)
│   ├── impl/StreakServiceImpl.java                (sửa: recompute dùng ghi đè; biến thể resetLongest)
│   ├── impl/BadgeServiceImpl.java                 (sửa: list gồm huy hiệu đã nhận nhưng đã tắt)
│   ├── impl/ChallengeServiceImpl.java             (sửa: get/list cho người đã tham gia thử thách đã tắt)
│   └── impl/LeaderboardServiceImpl.java           (sửa: chặn dưới 0 cho metric POINTS)
├── dto/request/game/
│   ├── CreateBadgeRequest.java, UpdateBadgeRequest.java       (sửa: bỏ code ở Update; + version, reason)
│   ├── CreateChallengeRequest.java, UpdateChallengeRequest.java (sửa: + version, reason)
│   ├── AdjustPointsRequest.java                   (mới)
│   └── AdjustStreakRequest.java                   (mới)
├── dto/response/game/
│   ├── AdminBadgeResponse.java, AdminChallengeResponse.java   (sửa: + trường mục 5.1/5.2)
│   ├── AdminGameOverviewResponse.java             (mới)
│   ├── AdminBadgeStatsResponse.java, AdminChallengeStatsResponse.java (mới)
│   ├── AdminBadgeRecipientItem.java, AdminChallengeParticipantItem.java (mới)
│   ├── AdminUserGameStateResponse.java            (mới)
│   ├── AdminPointTransactionItem.java             (mới)
│   └── AdminAdjustmentResponse.java               (mới)
├── model/game/
│   ├── Badge.java, Challenge.java                 (sửa: @Version version)
│   ├── GameAdjustment.java                        (mới)
│   ├── StreakDayOverride.java, StreakDayOverrideId.java (mới)
│   └── enums/PointSource.java                     (sửa: + ADMIN_ADJUSTMENT)
├── model/admin/enums/AdminAction.java             (sửa: +8 giá trị)
├── repository/game/
│   ├── BadgeRepository.java                       (sửa: JpaSpecificationExecutor, đếm theo huy hiệu)
│   ├── ChallengeRepository.java                   (sửa: JpaSpecificationExecutor, tìm theo huy hiệu)
│   ├── UserBadgeRepository.java                   (sửa: thống kê, người nhận)
│   ├── UserChallengeRepository.java               (sửa: thống kê, người tham gia)
│   ├── PointTransactionRepository.java            (sửa: sumAllByUser, sum theo nguồn, sổ cái phân trang)
│   ├── GameAdjustmentRepository.java              (mới)
│   └── StreakDayOverrideRepository.java           (mới)
├── config/GameProperties.java                     (sửa: + Admin { maxPointsAdjustment, adjustmentsEnabled })
└── common/ErrorCode.java                          (sửa: mã lỗi mục 5.5)

src/main/resources/db/migration/
└── V6__admin_gamification.sql                     (mới)

docs/api-specs/game.yaml                           (sửa: cập nhật phần Admin, thêm endpoint mới)
```

Giữ phong cách hiện có: DTO là `record`, validation Jakarta, constructor injection, `@Transactional` ở service, thời gian lấy từ bean `Clock`. Hai service cũ (`AdminBadgeService`, `AdminChallengeService`) giữ dạng interface + impl; service mới là class cụ thể theo mẫu `AdminActivityTypeService`.

**Sửa code hiện có (không phải tính năng mới)**

- `AdminBadgeServiceImpl`, `AdminChallengeServiceImpl`: thêm `AdminAuditService`, `Clock`, kiểm tra khóa; **cập nhật `AdminChallengeServiceImplTest`** vì constructor đổi.
- `BadgeServiceImpl.list`, `ChallengeServiceImpl.get/list`: vá G6, G8.
- `StreakServiceImpl.recompute`: dùng ghi đè; kiểm tra lại `StreakServiceImplTest`, `StreakMaintenanceJobTest` không đổi hành vi khi không có ghi đè.
- `LeaderboardServiceImpl.values`: chặn dưới 0; kiểm tra `LeaderboardServiceImplTest`.
- `GlobalExceptionHandler`: ánh xạ ràng buộc mới.
- `PointTransaction` + `PointSource`: giá trị enum mới.

---

## 8. Giao diện

React admin panel, các màn hình mới (đặt cạnh các màn hình của module 01 và 03):

| # | Màn hình | Đường dẫn gợi ý | Nội dung chính |
|---|---|---|---|
| 1 | Danh sách huy hiệu | `/gamification/badges` | Bảng: biểu tượng, tên, mã, quy tắc dạng chữ dễ hiểu ("Chuỗi dài nhất ≥ 7 ngày"), điểm, số người đã nhận, trạng thái, cờ "Chưa hỗ trợ" cho `WEIGHT_GOAL_REACHED`. Lọc theo trạng thái và loại quy tắc; công tắc bật/tắt có hộp xác nhận |
| 2 | Tạo/sửa huy hiệu | `/gamification/badges/new`, `/gamification/badges/:id` | Chọn `ruleType` thì ô `threshold` đổi theo (ẩn với `CHALLENGE`/`WEIGHT_GOAL_REACHED`, cố định 1 với `FIRST_LOG`). `code` chỉ nhập khi tạo. Trường bị khóa (`ruleType`, `threshold`) bị vô hiệu hóa kèm chú thích "đã có N người nhận". Ghi chú "huy hiệu được cấp ở lần hoạt động kế tiếp của người dùng". Hộp xác nhận nhập `reason` |
| 3 | Danh sách thử thách | `/gamification/challenges` | Bảng: tên, chỉ số, mục tiêu, thời gian, nhãn Sắp diễn ra/Đang diễn ra/Đã kết thúc, số người tham gia, trạng thái. Lọc theo trạng thái thời gian và `active` |
| 4 | Tạo/sửa thử thách | `/gamification/challenges/new`, `/gamification/challenges/:id` | Chọn ngày (hiển thị giờ VN). Câu mô tả sinh tự động ("Đạt mục tiêu nước trong 7/14 ngày"). `metric`/`targetValue` bị khóa khi có người tham gia. Chọn huy hiệu chỉ liệt kê huy hiệu `CHALLENGE` đang bật. Cảnh báo khi đổi thưởng: "chỉ áp dụng cho người hoàn thành sau" |
| 5 | Tổng quan Gamification | `/gamification` | Thẻ số liệu (huy hiệu, thử thách, người tham gia, tỷ lệ hoàn thành), biểu đồ đường cấp huy hiệu theo ngày, hai danh sách top. Bộ chọn khoảng ngày (7/30/90) |
| 6 | Chi tiết huy hiệu | `/gamification/badges/:id/stats` | Thẻ thống kê, biểu đồ theo ngày, bảng người nhận (tìm kiếm, lọc ngày, phân trang), liên kết sang hồ sơ người dùng |
| 7 | Chi tiết thử thách | `/gamification/challenges/:id/stats` | Phễu tham gia → hoàn thành/hết hạn/đang chạy, biểu đồ nhóm tiến độ, biểu đồ tham gia và hoàn thành theo ngày, bảng người tham gia (lọc trạng thái) |
| 8 | Tab "Game" trong chi tiết người dùng | `/users/:id/game` | Thẻ điểm (tổng, tuần này) và streak; bảng sổ cái điểm; bảng lịch sử điều chỉnh; nút **Điều chỉnh điểm** và **Bù/gỡ streak** |
| 9 | Lịch sử thay đổi | `/audit?targetType=BADGE\|CHALLENGE\|USER&targetId=...` | Dùng lại màn hình audit của module 01 |

**Màn hình 8: hai hộp thoại thao tác 🔴**

- **Điều chỉnh điểm:** ô số có dấu, ô lý do, dòng xem trước "Tổng điểm: 340 → 290" (tính phía client từ trạng thái đang xem, đối chiếu lại bằng phản hồi), bước xác nhận cuối nêu rõ người dùng và số điểm. Lỗi `POINTS_WOULD_GO_NEGATIVE` hiển thị tại ô số.
- **Bù/gỡ streak:** chọn thao tác (bù/gỡ/xóa ghi đè), chọn khoảng ngày (giới hạn ngày hợp lệ ở bộ chọn), **gọi `preview` rồi hiển thị bảng "trước → sau"** (`current`, `longest`, `lastCompletedDate`, huy hiệu có thể được cấp) trước khi cho bấm xác nhận. Ô "Đặt lại streak dài nhất" ẩn trong phần nâng cao, có cảnh báo.
- Mỗi hộp thoại sinh `clientRequestId` **một lần khi mở** và dùng lại cho mọi lần gửi trong phiên đó; nút gửi bị vô hiệu hóa khi đang chờ.

**Hành vi chung**

- `VERSION_CONFLICT`: thông báo "Dữ liệu đã được người khác sửa" kèm nút tải lại, không ghi đè.
- Mọi thay đổi nhạy cảm yêu cầu nhập `reason` trước khi gửi.
- Khi cờ `adjustments-enabled` tắt, các nút của màn hình 8 hiển thị trạng thái vô hiệu hóa kèm giải thích.

---

## 9. Các bước triển khai

Ước lượng thô cho 1 lập trình viên đã quen code base, giả định kế hoạch 01–03 đã xong phần nền tảng (kế hoạch 03 đã có trong repo ở commit `bf29f04`).

| Giai đoạn | Việc chính | Ngày công |
|---|---|---|
| 0. Vá lỗi và chốt ngữ nghĩa | Test tái hiện rồi sửa G4, G5, G6, G8; chốt D5 (mục 13 câu 3) | 1–1,5 |
| 1. Nền tảng | `V6`, entity (`@Version`, `GameAdjustment`, `StreakDayOverride`), `PointSource`, `AdminAction`, mã lỗi, `GlobalExceptionHandler`, `GameProperties.Admin`, `BadgeRuleCatalog` | 1–1,5 |
| 2. GM-01 hoàn thiện | Audit, khóa `code`/`ruleType`/`threshold`, khóa ngày thử thách, `version`, lọc/phân trang/chi tiết, `activate`/`deactivate`, kiểm tra liên kết huy hiệu–thử thách, cập nhật test cũ | 3–4 |
| 3. GM-02 thống kê | Truy vấn tổng hợp, 5 endpoint, định nghĩa chỉ số, test số liệu và múi giờ | 3–4 |
| 4a. GM-03 điểm | `PointService.adjust`, khóa, idempotency, giới hạn, ghi `game_adjustments` + audit, chặn dưới 0 ở bảng xếp hạng, trạng thái và sổ cái | 2–2,5 |
| 4b. GM-03 streak | `StreakEffectiveDates`, sửa `recompute`, biến thể `resetLongest`, `preview`, áp dụng, test bền qua recompute/job | 3–4 |
| 5. Giao diện admin | 9 màn hình, hộp thoại điều chỉnh có preview, xử lý `VERSION_CONFLICT` | 8–10 |
| 6. Kiểm thử, phát hành | Hoàn thiện test, Swagger, cập nhật `game.yaml`, UAT, bật cờ | 2–3 |
| **Tổng** | | **23,5–32,5** |

**Checklist**

- [ ] GĐ0: test hồi quy G4 (`FIRST_LOG` với `threshold = 5`), G5 (trùng `code` ra 409), G6 (huy hiệu đã nhận nhưng đã tắt vẫn hiện), G8 (người đã tham gia vẫn xem và hoàn thành thử thách đã tắt); sửa
- [ ] GĐ1: `V6` chạy sạch trên DB có seed; Hibernate validate qua; ràng buộc `points` đổi đúng (tìm theo định nghĩa, không đoán tên)
- [ ] GĐ2: mọi thao tác ghi có audit; khóa `BADGE_LOCKED`, `CHALLENGE_DATES_LOCKED`, `BADGE_RULE_NOT_SUPPORTED`; `AdminChallengeServiceImplTest` được cập nhật
- [ ] GĐ3: số liệu đúng trên bộ dữ liệu cố định; không `NaN`; ranh giới múi giờ đúng
- [ ] GĐ4a: điều chỉnh điểm idempotent, không âm tổng, bảng xếp hạng cập nhật
- [ ] GĐ4b: ghi đè bền qua sự kiện dữ liệu, job đêm và job giờ; `preview` khớp kết quả áp dụng
- [ ] GĐ5: chín màn hình, xem trước trước khi xác nhận điều chỉnh streak
- [ ] GĐ6: test, Swagger, tài liệu, UAT, bật `adjustments-enabled`

**Thứ tự bắt buộc:** GĐ0 và GĐ1 trước mọi thứ. Sau đó GM-01 (GĐ2), GM-02 (GĐ3) và GM-03 (GĐ4a, 4b) **độc lập nhau**, có thể làm song song. GĐ4b phụ thuộc phần tách `StreakEffectiveDates`.

**Nếu ra sớm:** GĐ0–2 trước (vá G1–G4 làm GM-01 an toàn), kèm GĐ4a nếu 🔴 là ưu tiên cao (điều chỉnh điểm đơn giản hơn streak). GĐ3 và GĐ4b làm sau.

---

## 10. Kiểm thử

Theo mẫu `AdminCatalogManagementIntegrationTest` (Testcontainers) cho tích hợp và `AdminChallengeServiceImplTest` (Mockito) cho đơn vị. Cổng JaCoCo yêu cầu ≥ 60% dòng cho `service/game/**`, nên phần service mới phải có test đơn vị.

| Nhóm | Trường hợp chính |
|---|---|
| Migration | `V6` chạy trên DB sau `V1`–`V5` có seed; các `CHECK` mới tồn tại; điểm âm chỉ chèn được với `ADMIN_ADJUSTMENT`, điểm `0` bị từ chối; `uq_game_adjustments_request` hoạt động; dữ liệu seed không bị đổi |
| Vá G4/G5 | `FIRST_LOG` với `threshold = 5` bị từ chối; trùng `code` ra `409 BADGE_CODE_EXISTS` kể cả khi hai yêu cầu đua nhau |
| Vá G6 | Người đã nhận huy hiệu, admin tắt huy hiệu: `GET /api/badges` vẫn trả huy hiệu đó với `earned = true`; người chưa nhận không thấy |
| Vá G8 | Thử thách đã tắt: người đã tham gia gọi `GET /api/challenges/{id}` vẫn được, vẫn hoàn thành và nhận thưởng; người mới `join` thì `CHALLENGE_NOT_JOINABLE` |
| Huy hiệu (GM-01) | `code` bất biến; `BADGE_LOCKED` khi đã có người nhận; `BADGE_RULE_NOT_SUPPORTED` với `WEIGHT_GOAL_REACHED`; `BADGE_LINKED_TO_ACTIVE_CHALLENGE`; PUT không đổi gì thì không audit, không tăng `version`; `activate`/`deactivate` lặp lại không audit |
| Thử thách (GM-01) | `targetValue` > số ngày với `*_DAYS`; `endDate` quá khứ khi tạo; `CHALLENGE_DATES_LOCKED`; `CHALLENGE_LOCKED` (đã có); `badgeId` không phải `CHALLENGE` hoặc đã tắt bị từ chối; lọc `state` đúng quanh ranh giới ngày giờ VN |
| Khóa lạc quan | Hai lần sửa cùng `version` thì lần hai nhận `VERSION_CONFLICT` (cả badge và challenge) |
| Thống kê (GM-02) | Bộ dữ liệu cố định (ví dụ 10 người: 5 `COMPLETED`, 2 `EXPIRED`, 3 `ACTIVE`) cho đúng `completionRate`, `finishedCompletionRate`; `participants = 0` cho `0`, không `NaN`; `pendingExpiry` đếm đúng người `ACTIVE` quá hạn; ranh giới múi giờ (tham gia lúc 23:30 UTC rơi vào ngày kế tiếp theo giờ VN); chuỗi theo ngày đủ ngày, ngày trống bằng 0; `pointsAwarded` lấy từ sổ cái, không từ `pointsReward`; `days` ngoài 1–365 thì `INVALID_PARAMETER`; phân trang và `q` ở danh sách người nhận/tham gia; người `DISABLED` đúng như định nghĩa `holderRate`; không trả dữ liệu sức khỏe |
| Điểm (GM-03) | Cộng và trừ đều ghi đúng dòng sổ cái; tổng về dưới 0 thì `POINTS_WOULD_GO_NEGATIVE`; gửi lại cùng `clientRequestId` + cùng nội dung chỉ ghi **một** dòng; khác nội dung thì `IDEMPOTENCY_KEY_REUSED`; hai yêu cầu trừ đồng thời không thể cùng vượt "không âm" (kiểm thử đa luồng); `thisWeek` đổi trong bảng xếp hạng và không âm; `award` vẫn từ chối `points ≤ 0` |
| Streak (GM-03) | `GRANT_DAYS` 3 ngày làm `current` đúng và **vẫn đúng** sau `recompute` do sự kiện dữ liệu, sau `recomputeActiveStreaks`, sau `resetExpiredStreaks`; `REVOKE_DAYS` cắt chuỗi và bền như trên; `CLEAR_OVERRIDES` trả về kết quả tự nhiên; `longest` không hạ khi `REVOKE_DAYS` mặc định, có hạ khi `resetLongest = true`; từ chối ngày tương lai (theo giờ **người dùng**), ngoài cửa sổ, trước ngày tạo tài khoản, quá 31 ngày, quá 100 ghi đè; `preview` bằng kết quả áp dụng; không đổi gì thì `changed = false` và không audit; đủ điều kiện thì cấp `STREAK_7` kèm điểm huy hiệu và nêu trong `badgesGranted` |
| Hồi quy `recompute` | Không có ghi đè thì kết quả giống hệt trước khi sửa (các test `StreakServiceImplTest` hiện có vẫn qua) |
| Audit và nguyên tử | Mỗi thao tác ghi đúng `action`, `targetType`, `targetId`, metadata trước/sau; lỗi ở bước audit thì toàn bộ thay đổi bị hoàn tác (không có điểm hay ghi đè mồ côi) |
| An toàn | Tự điều chỉnh cho chính mình → 403; cờ `adjustments-enabled = false` chặn mọi `POST`; metadata audit không chứa email/tên |
| Quyền | Người dùng thường → 403; admin bị vô hiệu hóa → 403; không có token → 401, cho mọi endpoint mới |
| Hợp đồng | `game.yaml` hợp lệ và không có `$ref` hỏng (có thể mở rộng `OpenApiSpecContractTest`, hiện chỉ kiểm `nutri`, `plan`, `food`, `profile`) |

---

## 11. Triển khai

1. **Kiểm tra dữ liệu trước khi chạy `V6`** trên DB thật (mong đợi 0 dòng cho các truy vấn đầu):

   ```sql
   SELECT code FROM badges WHERE code !~ '^[A-Z][A-Z0-9_]{1,49}$';

   SELECT code, rule_type, threshold FROM badges
   WHERE rule_type NOT IN ('STREAK_DAYS','FIRST_LOG','FRIENDS_COUNT',
                           'CHALLENGES_COMPLETED','WEIGHT_GOAL_REACHED','CHALLENGE')
      OR NOT (   (rule_type IN ('STREAK_DAYS','FRIENDS_COUNT','CHALLENGES_COMPLETED')
                  AND threshold IS NOT NULL AND threshold > 0)
              OR (rule_type = 'FIRST_LOG' AND threshold = 1)
              OR (rule_type IN ('WEIGHT_GOAL_REACHED','CHALLENGE') AND threshold IS NULL));

   SELECT count(*) FROM point_transactions WHERE points <= 0;   -- mong đợi 0

   -- xác nhận tên và nội dung CHECK gốc của point_transactions
   SELECT conname, pg_get_constraintdef(oid) FROM pg_constraint
   WHERE conrelid = 'point_transactions'::regclass AND contype = 'c';
   ```

   Nếu truy vấn thứ hai trả dòng, sửa dữ liệu (ví dụ đưa `threshold` về giá trị hợp lệ) **trước** khi chạy `V6`.

2. Sao lưu DB, chạy `V6`, triển khai backend, rồi mới bật giao diện admin. Với `point_transactions` lớn, tạo `idx_point_transactions_source` bằng `CREATE INDEX CONCURRENTLY` ở migration riêng (mục 4).
3. **Cờ an toàn:** triển khai với `app.game.admin.adjustments-enabled=false`. Sau UAT trên staging (điều chỉnh điểm, bù/gỡ streak, kiểm tra bền qua job), bật cờ ở production.
4. **Rollback:** `V6` thêm cột, bảng, index và ràng buộc; riêng `CHECK` của `point_transactions` là thay thế. Quay lại bản code cũ vẫn chạy được (code cũ chỉ chèn `points > 0` và chỉ đọc tổng qua truy vấn gộp, không nạp từng dòng). Lưu ý: nếu đã có dòng `ADMIN_ADJUSTMENT` âm, bảng xếp hạng bản cũ có thể hiển thị tổng âm vì chưa có phần chặn dưới 0. Muốn gỡ hẳn thì viết migration đảo ngược, không sửa `V6`.
5. **Tương thích mobile:** hình dạng response công khai không đổi (D15). Cần xác nhận mobile (a) xử lý được huy hiệu đã nhận nhưng đã tắt, (b) mở được chi tiết thử thách đã tắt mà người dùng đã tham gia (mục 13 câu 15).
6. Cập nhật tài liệu: phần Admin của `docs/api-specs/game.yaml` (đổi dạng danh sách sang phân trang, bỏ `code` ở PUT, thêm endpoint mới, mã lỗi mới) và mục "Quản trị người dùng (Admin)" trong `README` nếu liệt kê tính năng admin.
7. Theo dõi sau phát hành: số `VERSION_CONFLICT`; số lượng và tần suất `GAME_POINTS_ADJUSTED`, `GAME_STREAK_ADJUSTED` theo admin; log `GAME` lỗi recompute; thời gian phản hồi của `overview` (nếu chậm hơn khoảng 300 ms thì thêm cache ngắn bằng Redis, không làm trong kế hoạch này).

---

## 12. Tiêu chí hoàn thành

- [ ] `V6` chạy sạch trên DB có seed; Hibernate validate qua; điểm âm chỉ ghi được với `ADMIN_ADJUSTMENT`.
- [ ] GM-01: danh sách (lọc/phân trang), chi tiết, tạo, sửa, bật/tắt cho cả huy hiệu và thử thách; `code` bất biến; `ruleType`/`threshold` khóa khi đã có người nhận; `WEIGHT_GOAL_REACHED` không bật được.
- [ ] Mọi thao tác ghi GM-01 có audit kèm trước/sau và `reason` khi bắt buộc; `VERSION_CONFLICT` xử lý được ở API và giao diện.
- [ ] G6 và G8 đã vá, có test hồi quy; hình dạng response công khai không đổi.
- [ ] GM-02: năm endpoint thống kê đúng theo định nghĩa chỉ số ở 5.3; không `NaN`; đúng múi giờ VN; không lộ dữ liệu sức khỏe.
- [ ] GM-03 điểm: cộng/trừ có `reason`, idempotent, không làm tổng âm, bảng xếp hạng cập nhật, có sổ cái và lịch sử.
- [ ] GM-03 streak: bù/gỡ/xóa ghi đè có `preview`, **bền qua** `recompute`, job đêm và job giờ; huy hiệu được cấp đúng và nêu trong phản hồi.
- [ ] Không có API xóa; không điều chỉnh được cho chính mình; cờ `adjustments-enabled` hoạt động.
- [ ] Swagger và `game.yaml` mô tả đủ endpoint và mã lỗi mới.
- [ ] Bộ test ở mục 10 qua trong CI, gồm cổng JaCoCo `service/game/**` ≥ 60%.

---

## 13. Điểm cần bạn chốt

| # | Câu hỏi | Mặc định trong kế hoạch |
|---|---|---|
| 1 | Ý nghĩa ✅ / 🟡 / 🔴 trong danh sách yêu cầu có đúng như tôi hiểu (đã có nền / trung bình / cao hoặc rủi ro cao)? | Đúng; chỉ ảnh hưởng thứ tự làm ở mục 9 |
| 2 | Có cho **trừ** điểm không, hay chỉ cộng? Trừ thì có chặn tổng xuống dưới 0 không? | Cho trừ, chặn tổng dưới 0 |
| 3 | Ngữ nghĩa "tắt": thử thách tắt thì người đã tham gia vẫn chơi tiếp (D5) hay dừng hẳn? Huy hiệu tắt thì người đã nhận vẫn thấy? | Vẫn chơi tiếp và vẫn thấy; muốn dừng hẳn thì rút `endDate` |
| 4 | Streak: chỉ bù/gỡ theo ngày với xem trước, hay cần ô nhập thẳng "đặt streak = N"? Có hỗ trợ `resetLongest` không? | Chỉ bù/gỡ theo ngày; có `resetLongest` ở mục nâng cao |
| 5 | Đổi hai `GET` danh sách từ mảng sang `PageResponse`, bỏ `code` ở PUT, bắt buộc `version`: có client nào đang gọi các endpoint admin game hiện có không? | Chưa thấy client trong repo, đổi luôn; nếu có thì cho `version` tùy chọn một bản phát hành |
| 6 | Biên độ điều chỉnh: ±1000 điểm/lần, 31 ngày streak/lần. Có cần duyệt hai người (four-eyes) cho điều chỉnh lớn không? | Giữ giới hạn trên, không duyệt hai người |
| 7 | Điều chỉnh điểm tính vào tuần hiện tại (`occurred_at = now`) và tổng tuần chặn dưới 0 trên bảng xếp hạng. Có cần lùi ngày điều chỉnh về tuần trước không? | Không lùi ngày; chặn dưới 0 |
| 8 | Có thông báo cho người dùng khi bị điều chỉnh không (thông báo `SYSTEM` chung, không nêu lý do)? | Không |
| 9 | Có cần cấp/thu hồi huy hiệu thủ công cho từng người không (ngoài danh sách yêu cầu)? | Không làm; `BadgeService.grant` đã có nếu sau này cần |
| 10 | `WEIGHT_GOAL_REACHED`: nối tín hiệu "đạt mục tiêu cân nặng" ở một kế hoạch riêng, hay giữ chặn bật? | Giữ chặn (`BADGE_RULE_NOT_SUPPORTED`) |
| 11 | Ai được điều chỉnh: mọi `ADMIN` hay cần vai trò riêng (hiện chỉ có `ADMIN` và `USER`)? | Mọi `ADMIN`, có audit, chặn tự điều chỉnh |
| 12 | Cờ `app.game.admin.adjustments-enabled` mặc định tắt ở production đến khi UAT xong? | Có |
| 13 | Thống kê có loại người dùng `DISABLED` khỏi `holderRate` không? | Có (cả tử số lẫn mẫu số chỉ tính người `ACTIVE`); các số đếm khác tính mọi dòng lịch sử |
| 14 | Có cần xuất CSV danh sách người nhận/tham gia? (Nếu có: chống CSV injection cho ô bắt đầu bằng `=`, `+`, `-`, `@`.) | Không làm trong kế hoạch này |
| 15 | Mobile hiện xử lý thế nào với huy hiệu đã nhận nhưng đã tắt, và chi tiết thử thách đã tắt mà người dùng đã tham gia? | Cần xác nhận với mobile trước khi phát hành G6/G8 |
