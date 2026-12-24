-- ============================================================================
-- Kallo Admin — DEMO / SEED DATA cho các trang giao diện admin
-- ----------------------------------------------------------------------------
-- Yêu cầu : đã chạy Flyway V1 (schema) + V2 (danh mục: activity_types, badges,
--           chronic_conditions, ingredients, foods...). File này KHÔNG tạo lại
--           danh mục, chỉ thêm dữ liệu vận hành để các trang admin có nội dung:
--
--   Dashboard / Users / User detail  -> users, refresh_tokens, device_tokens,
--                                        user_health_profiles, logs, game
--   Foods                            -> KHÔNG tạo món mới: chỉ dùng 167 món danh mục V2
--                                        (67 VietFood68 + 100 món mở rộng);
--   Barcode                          -> barcode_lookup_failures (chỉ OPEN/IGNORED)
--   Badges / Gamification            -> user_badges, point_transactions,
--                                        game_adjustments, streak_day_overrides
--   Notifications (templates/campaign)-> notification_templates, notification_campaigns,
--                                        notifications, notification_settings
--   Audit log                         -> admin_audit_logs
--
-- Cách chạy : psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f kallo_admin_seed.sql
-- Chạy lại  : an toàn (id cố định + ON CONFLICT DO NOTHING / WHERE NOT EXISTS).
-- Ngày giờ  : tính tương đối theo now() nên dashboard luôn có dữ liệu "gần đây".
--
-- TÀI KHOẢN ĐĂNG NHẬP DEMO (mật khẩu chung: Kallo@2026)
--   admin@kallo.vn        (ADMIN)
--   moderator@kallo.vn    (ADMIN)
--   Người dùng thường: an.nguyen@example.com ... (cùng mật khẩu)
--
-- CHỈ DÙNG CHO DEV/STAGING. Đừng chạy trên production.
-- ============================================================================

BEGIN;

-- Hash BCrypt (cost 12) của 'Kallo@2026'
CREATE TEMP TABLE _seed_cfg AS
SELECT '$2a$12$ZpdFTNESuBr.Ero4239jMeu9Y87in2UVxT7dn1TgafrPMFmi6Z8iS'::text AS pwd_hash,
       (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date                        AS today;

-- ============================================================================
-- 1. USERS  (2 admin + 30 người dùng; 3 bị khóa; 4 đăng nhập Google; 5 chưa xác thực)
--    id: a0000000-0000-0000-0000-0000000000NN
-- ============================================================================
INSERT INTO users (id, email, email_verified, password_hash, google_sub, auth_provider,
                   display_name, role, status, timezone, created_at, updated_at)
SELECT ('a0000000-0000-0000-0000-' || lpad(v.n::text, 12, '0'))::uuid,
       v.email,
       v.verified,
       CASE WHEN v.provider = 'LOCAL'  THEN c.pwd_hash END,
       CASE WHEN v.provider = 'GOOGLE' THEN 'google-sub-' || lpad(v.n::text, 4, '0') END,
       v.provider,
       v.name,
       v.role,
       v.status,
       'Asia/Ho_Chi_Minh',
       now() - make_interval(days => v.days_ago, hours => (v.n * 7) % 24),
       now() - make_interval(days => LEAST(v.days_ago, v.n % 6))
FROM _seed_cfg c,
(VALUES
 -- n, email, name, provider, verified, role, status, days_ago
 (1,  'admin@kallo.vn',               'Quản trị viên Kallo',  'LOCAL',  TRUE,  'ADMIN', 'ACTIVE',   180),
 (2,  'moderator@kallo.vn',           'Kiểm duyệt viên',      'LOCAL',  TRUE,  'ADMIN', 'ACTIVE',   150),
 (3,  'an.nguyen@example.com',        'Nguyễn Văn An',        'LOCAL',  TRUE,  'USER',  'ACTIVE',   120),
 (4,  'binh.tran@example.com',        'Trần Thị Bình',        'LOCAL',  TRUE,  'USER',  'ACTIVE',   118),
 (5,  'cuong.le@example.com',         'Lê Quốc Cường',        'GOOGLE', TRUE,  'USER',  'ACTIVE',   110),
 (6,  'dung.pham@example.com',        'Phạm Thùy Dung',       'LOCAL',  TRUE,  'USER',  'ACTIVE',   105),
 (7,  'em.hoang@example.com',         'Hoàng Minh Em',        'LOCAL',  TRUE,  'USER',  'ACTIVE',   100),
 (8,  'phuong.vu@example.com',        'Vũ Thanh Phương',      'GOOGLE', TRUE,  'USER',  'ACTIVE',    96),
 (9,  'giang.dang@example.com',       'Đặng Hương Giang',     'LOCAL',  TRUE,  'USER',  'ACTIVE',    90),
 (10, 'hieu.bui@example.com',         'Bùi Trung Hiếu',       'LOCAL',  TRUE,  'USER',  'ACTIVE',    85),
 (11, 'khanh.do@example.com',         'Đỗ Gia Khánh',         'LOCAL',  TRUE,  'USER',  'ACTIVE',    80),
 (12, 'lan.ngo@example.com',          'Ngô Mai Lan',          'GOOGLE', TRUE,  'USER',  'ACTIVE',    74),
 (13, 'minh.duong@example.com',       'Dương Quang Minh',     'LOCAL',  TRUE,  'USER',  'ACTIVE',    70),
 (14, 'nga.ly@example.com',           'Lý Thị Ngà',           'LOCAL',  TRUE,  'USER',  'ACTIVE',    66),
 (15, 'oanh.truong@example.com',      'Trương Kim Oanh',      'LOCAL',  TRUE,  'USER',  'ACTIVE',    60),
 (16, 'phong.dinh@example.com',       'Đinh Hoài Phong',      'LOCAL',  TRUE,  'USER',  'ACTIVE',    55),
 (17, 'quynh.ha@example.com',         'Hà Ngọc Quỳnh',        'LOCAL',  TRUE,  'USER',  'ACTIVE',    52),
 (18, 'son.lam@example.com',          'Lâm Thái Sơn',         'GOOGLE', TRUE,  'USER',  'ACTIVE',    48),
 (19, 'thao.phan@example.com',        'Phan Thanh Thảo',      'LOCAL',  TRUE,  'USER',  'ACTIVE',    44),
 (20, 'tuan.mai@example.com',         'Mai Anh Tuấn',         'LOCAL',  TRUE,  'USER',  'ACTIVE',    40),
 (21, 'uyen.cao@example.com',         'Cao Phương Uyên',      'LOCAL',  TRUE,  'USER',  'ACTIVE',    36),
 (22, 'viet.ta@example.com',          'Tạ Hoàng Việt',        'LOCAL',  TRUE,  'USER',  'ACTIVE',    32),
 (23, 'xuan.chau@example.com',        'Châu Thị Xuân',        'LOCAL',  TRUE,  'USER',  'ACTIVE',    28),
 (24, 'yen.luu@example.com',          'Lưu Hải Yến',          'LOCAL',  TRUE,  'USER',  'ACTIVE',    24),
 (25, 'bao.vo@example.com',           'Võ Gia Bảo',           'LOCAL',  TRUE,  'USER',  'ACTIVE',    20),
 (26, 'chi.trinh@example.com',        'Trịnh Linh Chi',       'GOOGLE', TRUE,  'USER',  'ACTIVE',    16),
 -- Hồ sơ chưa hoàn tất / chưa xác thực email / bị khóa
 (27, 'duc.kieu@example.com',         'Kiều Minh Đức',        'LOCAL',  FALSE, 'USER',  'ACTIVE',    12),
 (28, 'hanh.la@example.com',          'La Thúy Hạnh',         'LOCAL',  FALSE, 'USER',  'ACTIVE',     9),
 (29, 'khoa.thai@example.com',        'Thái Đăng Khoa',       'LOCAL',  FALSE, 'USER',  'ACTIVE',     6),
 (30, 'long.huynh@example.com',       'Huỳnh Bảo Long',       'LOCAL',  TRUE,  'USER',  'DISABLED',  95),
 (31, 'mai.tong@example.com',         'Tống Tuyết Mai',       'GOOGLE', TRUE,  'USER',  'DISABLED',  62),
 (32, 'nam.quach@example.com',        'Quách Hải Nam',        'LOCAL',  FALSE, 'USER',  'DISABLED',  30)
) AS v(n, email, name, provider, verified, role, status, days_ago)
ON CONFLICT DO NOTHING;

UPDATE users SET tokens_valid_after = now() - interval '2 days'
WHERE status = 'DISABLED' AND tokens_valid_after IS NULL;

-- ----------------------------------------------------------------------------
-- 1b. Phiên đăng nhập (refresh_tokens) -> "Phiên đăng nhập" ở User detail
-- ----------------------------------------------------------------------------
INSERT INTO refresh_tokens (user_id, family_id, token_hash, device_info, expires_at, revoked_at, created_at)
SELECT u.id,
       md5('family:' || u.id::text || ':' || s.k)::uuid,
       md5('tok1:' || u.id::text || ':' || s.k) || md5('tok2:' || u.id::text || ':' || s.k),
       (ARRAY['Pixel 8 · Android 15 · Kallo 1.4.2',
              'iPhone 15 · iOS 18.2 · Kallo 1.4.2',
              'Samsung Galaxy S23 · Android 14 · Kallo 1.4.1',
              'iPhone 13 · iOS 17.6 · Kallo 1.3.9',
              'Xiaomi 13T · Android 14 · Kallo 1.4.0',
              'Chrome 131 · Windows 11 · Kallo Admin'])[1 + abs(hashtext(u.id::text || s.k::text)) % 6],
       now() + interval '30 days' - make_interval(days => s.k * 3),
       CASE WHEN u.status = 'DISABLED' THEN now() - interval '2 days'
            WHEN s.k = 2 AND abs(hashtext(u.id::text)) % 4 = 0 THEN now() - interval '5 days' END,
       now() - make_interval(days => s.k * 3, hours => abs(hashtext(u.id::text)) % 20)
FROM users u
CROSS JOIN generate_series(0, 2) AS s(k)
WHERE u.id::text LIKE 'a0000000-%'
  AND NOT (u.email_verified = FALSE AND s.k > 0)
  AND NOT (s.k = 2 AND abs(hashtext(u.id::text)) % 3 = 0)
ON CONFLICT (token_hash) DO NOTHING;

-- ----------------------------------------------------------------------------
-- 1c. Token thiết bị (FCM) -> dùng cho ước lượng đối tượng chiến dịch
-- ----------------------------------------------------------------------------
INSERT INTO device_tokens (user_id, token, platform, locale, app_version, last_seen_at, created_at)
SELECT u.id,
       'fcm-seed-' || md5(u.id::text || ':dev'),
       CASE WHEN abs(hashtext(u.id::text)) % 5 < 3 THEN 'ANDROID' ELSE 'IOS' END,
       CASE WHEN abs(hashtext(u.id::text)) % 9 = 0 THEN 'en' ELSE 'vi' END,
       (ARRAY['1.4.2','1.4.2','1.4.1','1.4.0','1.3.9'])[1 + abs(hashtext(u.id::text || 'v')) % 5],
       now() - make_interval(hours => abs(hashtext(u.id::text || 'ls')) % 96),
       u.created_at + interval '5 minutes'
FROM users u
WHERE u.id::text LIKE 'a0000000-%' AND u.role = 'USER' AND u.status = 'ACTIVE' AND u.email_verified
ON CONFLICT (token) DO NOTHING;

INSERT INTO notification_settings (user_id, language, push_enabled, meal_breakfast_time, meal_lunch_time, meal_dinner_time,
                                   dnd_enabled, social_enabled, created_at, updated_at)
SELECT u.id,
       CASE WHEN abs(hashtext(u.id::text)) % 9 = 0 THEN 'en' ELSE 'vi' END,
       abs(hashtext(u.id::text || 'p')) % 10 <> 0,
       '07:00', '11:45', '18:30',
       abs(hashtext(u.id::text || 'd')) % 6 = 0,
       TRUE, u.created_at, u.created_at
FROM users u
WHERE u.id::text LIKE 'a0000000-%' AND u.role = 'USER'
ON CONFLICT (user_id) DO NOTHING;

-- ============================================================================
-- 2. HỒ SƠ SỨC KHỎE (24 người dùng đầu có hồ sơ; BMR/TDEE/macro tính theo Mifflin-St Jeor)
-- ============================================================================
INSERT INTO user_health_profiles (
    user_id, gender, dob, height_cm, weight_kg, activity_level, goal_type, target_weight_kg, weekly_rate_kg,
    bmr, tdee, daily_calorie_goal, carb_grams, protein_grams, fat_grams, water_liters, step_goal,
    latest_logged_weight_kg, created_at, updated_at)
SELECT ('a0000000-0000-0000-0000-' || lpad(p.n::text, 12, '0'))::uuid,
       p.gender, p.dob, p.h, p.w, p.lvl, p.goal,
       CASE WHEN p.goal = 'MAINTAIN_WEIGHT' THEN NULL ELSE p.tw END,
       CASE WHEN p.goal = 'MAINTAIN_WEIGHT' THEN 0.00 ELSE p.rate END,
       round(x.bmr, 2), round(x.tdee, 2), round(x.goal_kcal, 2),
       round(x.goal_kcal * 0.50 / 4, 2), round(x.goal_kcal * 0.25 / 4, 2), round(x.goal_kcal * 0.25 / 9, 2),
       round(p.w * 0.035, 2),
       CASE p.lvl WHEN 'SEDENTARY' THEN 6000 WHEN 'LIGHTLY_ACTIVE' THEN 8000 WHEN 'MODERATELY_ACTIVE' THEN 10000 ELSE 12000 END,
       p.w,
       now() - make_interval(days => 100 - p.n * 3), now() - make_interval(days => p.n % 7)
FROM (VALUES
 -- n, gender, dob, h, w, activity_level, goal, target, rate
 (3,  'MALE',   DATE '1995-03-14', 172.0, 78.0, 'LIGHTLY_ACTIVE',    'LOSE_WEIGHT',     72.0, 0.50),
 (4,  'FEMALE', DATE '1998-07-02', 160.0, 62.0, 'MODERATELY_ACTIVE', 'LOSE_WEIGHT',     56.0, 0.40),
 (5,  'MALE',   DATE '1992-11-21', 178.0, 70.0, 'VERY_ACTIVE',       'GAIN_WEIGHT',     75.0, 0.30),
 (6,  'FEMALE', DATE '2000-01-09', 158.0, 54.0, 'LIGHTLY_ACTIVE',    'MAINTAIN_WEIGHT', NULL, 0.00),
 (7,  'MALE',   DATE '1989-05-30', 170.0, 85.0, 'SEDENTARY',         'LOSE_WEIGHT',     76.0, 0.50),
 (8,  'FEMALE', DATE '1996-09-17', 165.0, 58.0, 'MODERATELY_ACTIVE', 'MAINTAIN_WEIGHT', NULL, 0.00),
 (9,  'FEMALE', DATE '1993-12-05', 162.0, 68.0, 'LIGHTLY_ACTIVE',    'LOSE_WEIGHT',     60.0, 0.50),
 (10, 'MALE',   DATE '2001-04-25', 175.0, 63.0, 'MODERATELY_ACTIVE', 'GAIN_WEIGHT',     68.0, 0.30),
 (11, 'MALE',   DATE '1987-08-11', 168.0, 82.0, 'SEDENTARY',         'LOSE_WEIGHT',     74.0, 0.40),
 (12, 'FEMALE', DATE '1999-02-28', 156.0, 51.0, 'LIGHTLY_ACTIVE',    'GAIN_WEIGHT',     54.0, 0.20),
 (13, 'MALE',   DATE '1994-10-03', 180.0, 88.0, 'MODERATELY_ACTIVE', 'LOSE_WEIGHT',     80.0, 0.50),
 (14, 'FEMALE', DATE '1990-06-19', 159.0, 66.0, 'SEDENTARY',         'LOSE_WEIGHT',     58.0, 0.40),
 (15, 'FEMALE', DATE '1997-03-08', 163.0, 55.0, 'VERY_ACTIVE',       'MAINTAIN_WEIGHT', NULL, 0.00),
 (16, 'MALE',   DATE '1991-01-27', 173.0, 74.0, 'LIGHTLY_ACTIVE',    'MAINTAIN_WEIGHT', NULL, 0.00),
 (17, 'FEMALE', DATE '2002-11-12', 161.0, 49.0, 'LIGHTLY_ACTIVE',    'GAIN_WEIGHT',     52.0, 0.20),
 (18, 'MALE',   DATE '1985-09-23', 171.0, 91.0, 'SEDENTARY',         'LOSE_WEIGHT',     80.0, 0.60),
 (19, 'FEMALE', DATE '1995-05-15', 164.0, 60.0, 'MODERATELY_ACTIVE', 'LOSE_WEIGHT',     55.0, 0.30),
 (20, 'MALE',   DATE '1998-12-31', 176.0, 69.0, 'EXTRA_ACTIVE',      'MAINTAIN_WEIGHT', NULL, 0.00),
 (21, 'FEMALE', DATE '1988-07-07', 157.0, 64.0, 'LIGHTLY_ACTIVE',    'LOSE_WEIGHT',     57.0, 0.40),
 (22, 'MALE',   DATE '2000-02-14', 182.0, 72.0, 'VERY_ACTIVE',       'GAIN_WEIGHT',     78.0, 0.40),
 (23, 'FEMALE', DATE '1992-04-01', 160.0, 59.0, 'MODERATELY_ACTIVE', 'MAINTAIN_WEIGHT', NULL, 0.00),
 (24, 'FEMALE', DATE '1996-10-26', 166.0, 71.0, 'SEDENTARY',         'LOSE_WEIGHT',     63.0, 0.50),
 (25, 'MALE',   DATE '2003-08-18', 174.0, 66.0, 'MODERATELY_ACTIVE', 'GAIN_WEIGHT',     70.0, 0.30),
 (26, 'FEMALE', DATE '1994-01-05', 158.0, 52.0, 'LIGHTLY_ACTIVE',    'MAINTAIN_WEIGHT', NULL, 0.00)
) AS p(n, gender, dob, h, w, lvl, goal, tw, rate)
CROSS JOIN LATERAL (
    SELECT (10 * p.w + 6.25 * p.h - 5 * date_part('year', age(p.dob))::numeric
           + CASE p.gender WHEN 'MALE' THEN 5 ELSE -161 END)::numeric AS bmr
) b
CROSS JOIN LATERAL (
    SELECT b.bmr,
           b.bmr * CASE p.lvl WHEN 'SEDENTARY' THEN 1.2 WHEN 'LIGHTLY_ACTIVE' THEN 1.375
                              WHEN 'MODERATELY_ACTIVE' THEN 1.55 WHEN 'VERY_ACTIVE' THEN 1.725 ELSE 1.9 END AS tdee
) t
CROSS JOIN LATERAL (
    SELECT t.bmr, t.tdee,
           CASE p.goal
             WHEN 'LOSE_WEIGHT' THEN GREATEST(t.tdee - p.rate * 7700 / 7, t.bmr, 1200)
             WHEN 'GAIN_WEIGHT' THEN t.tdee + p.rate * 7700 / 7
             ELSE t.tdee END AS goal_kcal
) x
ON CONFLICT (user_id) DO NOTHING;

-- Bệnh nền (đếm "người dùng bị ảnh hưởng" ở trang Bệnh nền)
INSERT INTO user_chronic_conditions (user_id, condition_id, diagnosed_at, note)
SELECT ('a0000000-0000-0000-0000-' || lpad(v.n::text, 12, '0'))::uuid,
       ('20000000-0000-0000-0000-' || lpad(v.c::text, 12, '0'))::uuid,
       current_date - v.days, v.note
FROM (VALUES
 (7, 1, 900, 'Theo dõi đường huyết hàng tháng'),
 (11, 3, 1500, 'Huyết áp 140/90, đang dùng thuốc'),
 (13, 3, 600, NULL),
 (14, 1, 400, 'Tiểu đường thai kỳ trước đây'),
 (18, 1, 2000, 'Kiểm soát bằng chế độ ăn'),
 (18, 3, 1200, NULL),
 (9, 2, 3000, 'Dùng insulin')
) AS v(n, c, days, note)
WHERE EXISTS (SELECT 1 FROM chronic_conditions WHERE id = ('20000000-0000-0000-0000-' || lpad(v.c::text, 12, '0'))::uuid)
ON CONFLICT DO NOTHING;

-- Dị ứng (nguyên liệu dị ứng 00000000-...-0001..0010 đã có trong V2)
INSERT INTO user_allergies (user_id, ingredient_id, note)
SELECT ('a0000000-0000-0000-0000-' || lpad(v.n::text, 12, '0'))::uuid,
       ('00000000-0000-0000-0000-' || lpad(v.i::text, 12, '0'))::uuid, v.note
FROM (VALUES
 (3, 1, 'Dị ứng đậu phộng nặng'), (4, 8, 'Nổi mề đay khi ăn tôm cua'), (6, 2, 'Không dung nạp lactose'),
 (9, 3, NULL), (12, 8, NULL), (12, 10, 'Ốc, nghêu'), (15, 6, 'Celiac nhẹ'), (21, 5, NULL), (24, 7, NULL)
) AS v(n, i, note)
WHERE EXISTS (SELECT 1 FROM ingredients WHERE id = ('00000000-0000-0000-0000-' || lpad(v.i::text, 12, '0'))::uuid)
ON CONFLICT DO NOTHING;

-- ============================================================================
-- 3. NHẬT KÝ 30 NGÀY: cân nặng, vòng eo/hông, ăn uống, nước, vận động
--    Mức độ chăm chỉ (act) của từng user quyết định xác suất có log mỗi ngày.
-- ============================================================================
CREATE TEMP TABLE _seed_users AS
SELECT u.id AS user_id,
       p.weight_kg, p.gender, p.daily_calorie_goal, p.water_liters, p.goal_type, p.target_weight_kg,
       -- 95% = rất chăm, 25% = gần như bỏ app
       CASE WHEN rn <= 8 THEN 95 WHEN rn <= 16 THEN 75 WHEN rn <= 21 THEN 50 ELSE 25 END AS act,
       -- vài người đã "rời bỏ": không có log trong N ngày gần nhất
       CASE WHEN rn IN (20, 22, 23) THEN 10 WHEN rn = 24 THEN 20 ELSE 0 END AS lapsed_days
FROM (SELECT u.*, row_number() OVER (ORDER BY u.created_at) AS rn
      FROM users u WHERE u.id::text LIKE 'a0000000-%' AND u.role = 'USER' AND u.status = 'ACTIVE') u
JOIN user_health_profiles p ON p.user_id = u.id;

-- 3a. Cân nặng (mỗi ~7 ngày, xu hướng về mục tiêu)
INSERT INTO weight_logs (user_id, client_uuid, weight_kg, logged_at, note, created_at, updated_at)
SELECT s.user_id,
       md5('wl:' || s.user_id::text || ':' || d.k)::uuid,
       round((s.weight_kg
              + CASE s.goal_type WHEN 'LOSE_WEIGHT' THEN 0.35 * d.k WHEN 'GAIN_WEIGHT' THEN -0.25 * d.k ELSE 0.15 * ((d.k % 2) * 2 - 1) END
              + ((abs(hashtext(s.user_id::text || d.k)) % 7) - 3) * 0.1)::numeric, 1),
       ((c.today - (d.k * 7 + abs(hashtext(s.user_id::text)) % 3)) + time '07:10') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       CASE WHEN d.k = 0 THEN 'Cân buổi sáng' END,
       now(), now()
FROM _seed_users s, _seed_cfg c, generate_series(0, 4) AS d(k)
WHERE s.lapsed_days = 0 OR d.k >= 2
ON CONFLICT (user_id, client_uuid) DO NOTHING;

-- 3b. Số đo vòng eo / hông (2 tuần/lần)
INSERT INTO body_metrics (user_id, client_uuid, waist_cm, hip_cm, logged_at, created_at, updated_at)
SELECT s.user_id, md5('bm:' || s.user_id::text || ':' || d.k)::uuid,
       round((CASE s.gender WHEN 'MALE' THEN 86 ELSE 72 END + (s.weight_kg - 65) * 0.35 + d.k * 0.4)::numeric, 1),
       round((CASE s.gender WHEN 'MALE' THEN 96 ELSE 94 END + (s.weight_kg - 65) * 0.25)::numeric, 1),
       ((c.today - d.k * 14) + time '07:20') AT TIME ZONE 'Asia/Ho_Chi_Minh', now(), now()
FROM _seed_users s, _seed_cfg c, generate_series(0, 2) AS d(k)
WHERE s.act >= 50
ON CONFLICT (user_id, client_uuid) DO NOTHING;

-- 3c. Nhật ký bữa ăn (sáng/trưa/tối/phụ) lấy món từ danh mục hệ thống
--     CHỈ dùng đúng 167 món của V2: id ...0000-0043 (VietFood68) và ...0101-0200 (mở rộng).
CREATE TEMP TABLE _catalog_foods AS
SELECT id FROM foods
WHERE owner_user_id IS NULL AND deleted_at IS NULL AND source = 'SYSTEM'
  AND (id BETWEEN '10000000-0000-0000-0000-000000000000'::uuid AND '10000000-0000-0000-0000-000000000043'::uuid
    OR id BETWEEN '10000000-0000-0000-0000-000000000101'::uuid AND '10000000-0000-0000-0000-000000000200'::uuid);

DO $$
DECLARE n int;
BEGIN
    SELECT count(*) INTO n FROM _catalog_foods;
    IF n <> 167 THEN
        RAISE EXCEPTION 'Danh mục món ăn V2 phải có đúng 167 món, hiện có % (kiểm tra Flyway V2__data.sql)', n;
    END IF;
END $$;

CREATE TEMP TABLE _seed_foods AS
SELECT f.*, m.meal_type,
       row_number() OVER (PARTITION BY m.meal_type ORDER BY f.id) AS rn,
       count(*)     OVER (PARTITION BY m.meal_type)               AS cnt
FROM foods f
JOIN (VALUES ('BREAKFAST'), ('LUNCH'), ('DINNER'), ('SNACK')) AS m(meal_type)
  ON f.suitable_meal_types @> jsonb_build_array(m.meal_type)
WHERE f.id IN (SELECT id FROM _catalog_foods);

INSERT INTO user_food_logs (
    user_id, food_id, meal_type, serving_name, serving_grams, serving_quantity, source, logged_date, logged_at,
    calories, protein_g, carbs_g, fat_g, sugar_g, fiber_g, ai_predicted_class_id,
    feedback_given, user_consented_feedback, client_uuid, created_at, updated_at)
SELECT s.user_id, f.id, m.meal_type, f.default_serving_name,
       round((f.default_serving_grams * q.qty)::numeric, 1), q.qty,
       src.source, d.local_date, ts.logged_at,
       round((f.calories_per_serving * q.qty)::numeric, 1),
       round((f.protein_per_serving  * q.qty)::numeric, 1),
       round((f.carbs_per_serving    * q.qty)::numeric, 1),
       round((f.fat_per_serving      * q.qty)::numeric, 1),
       round((f.sugar_per_serving    * q.qty)::numeric, 1),
       round((f.fiber_per_serving    * q.qty)::numeric, 1),
       CASE WHEN src.source = 'AI_PHOTO' THEN f.vietfood_class_id END,
       src.source = 'AI_PHOTO' AND abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it)) % 3 = 0,
       src.source = 'AI_PHOTO' AND abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it)) % 3 = 0,
       md5('fl:' || s.user_id::text || ':' || d.local_date::text || ':' || m.meal_type || m.it)::uuid,
       ts.logged_at, ts.logged_at
FROM _seed_users s
CROSS JOIN _seed_cfg c
CROSS JOIN generate_series(0, 29) AS dd(k)
CROSS JOIN LATERAL (SELECT c.today - dd.k AS local_date) d
CROSS JOIN (VALUES ('BREAKFAST', 1, time '07:20', 90), ('BREAKFAST', 2, time '07:25', 30),
                   ('LUNCH',     1, time '12:05', 95), ('LUNCH',     2, time '12:10', 75),
                   ('DINNER',    1, time '18:40', 90), ('DINNER',    2, time '18:45', 70),
                   ('SNACK',     1, time '15:30', 35)) AS m(meal_type, it, mt, prob)
CROSS JOIN LATERAL (
    SELECT (d.local_date + m.mt + make_interval(mins => abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it || 't')) % 40))
           AT TIME ZONE 'Asia/Ho_Chi_Minh' AS logged_at
) ts
CROSS JOIN LATERAL (
    SELECT (ARRAY[0.5, 1.0, 1.0, 1.0, 1.0, 1.5, 2.0])[1 + abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it || 'q')) % 7]::numeric AS qty,
           (ARRAY['AI_PHOTO','AI_PHOTO','SEARCH','SEARCH','SEARCH','COPY','VOICE','MEAL_PLAN'])
             [1 + abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it || 's')) % 8] AS source
) AS q_src(qty, source)
CROSS JOIN LATERAL (SELECT q_src.qty AS qty) q
CROSS JOIN LATERAL (SELECT q_src.source AS source) src
JOIN _seed_foods f
  ON f.meal_type = m.meal_type
 AND f.rn = 1 + abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it)) % f.cnt
WHERE dd.k >= s.lapsed_days
  AND ts.logged_at <= now()
  AND abs(hashtext(s.user_id::text || d.local_date::text || m.meal_type || m.it || 'p')) % 100 < (m.prob * s.act / 100)
ON CONFLICT (user_id, client_uuid) DO NOTHING;

-- 3d. Nước uống
INSERT INTO water_logs (user_id, amount_ml, logged_date, logged_at, client_uuid, created_at, updated_at)
SELECT s.user_id,
       (ARRAY[200, 250, 300, 350, 500])[1 + abs(hashtext(s.user_id::text || d.local_date::text || e.i)) % 5],
       d.local_date,
       ts.logged_at,
       md5('wt:' || s.user_id::text || ':' || d.local_date::text || ':' || e.i)::uuid,
       ts.logged_at, ts.logged_at
FROM _seed_users s
CROSS JOIN _seed_cfg c
CROSS JOIN generate_series(0, 29) AS dd(k)
CROSS JOIN LATERAL (SELECT c.today - dd.k AS local_date) d
CROSS JOIN generate_series(1, 8) AS e(i)
CROSS JOIN LATERAL (
    SELECT (d.local_date + time '07:00' + make_interval(hours => e.i * 2, mins => abs(hashtext(s.user_id::text || d.local_date::text || e.i || 'm')) % 40))
           AT TIME ZONE 'Asia/Ho_Chi_Minh' AS logged_at
) ts
WHERE dd.k >= s.lapsed_days
  AND ts.logged_at <= now()
  AND e.i <= 3 + abs(hashtext(s.user_id::text || d.local_date::text || 'n')) % 5      -- 3..7 lần/ngày
  AND abs(hashtext(s.user_id::text || d.local_date::text || 'w')) % 100 < s.act
ON CONFLICT (user_id, client_uuid) DO NOTHING;

-- 3e. Vận động (≈ 35% ngày có tập, theo mức chăm chỉ)
INSERT INTO activity_logs (
    user_id, client_uuid, activity_type, intensity, met, weight_kg_used, duration_min, distance_km,
    calories_burned, source, external_id, started_at, ended_at, note, created_at, updated_at)
SELECT s.user_id,
       md5('al:' || s.user_id::text || ':' || d.local_date::text)::uuid,
       a.code, 'MODERATE', a.met_moderate, s.weight_kg, x.dur,
       CASE WHEN a.has_distance THEN round((x.dur / 60.0 * (CASE a.category WHEN 'RUNNING' THEN 9 WHEN 'CYCLING' THEN 16 ELSE 5 END))::numeric, 2) END,
       round((a.met_moderate * s.weight_kg * x.dur / 60.0)::numeric, 1),
       x.src,
       CASE WHEN x.src = 'HEALTH_CONNECT' THEN 'hc-' || md5(s.user_id::text || d.local_date::text) END,
       x.started_at, x.started_at + make_interval(mins => x.dur),
       CASE WHEN x.dur >= 60 THEN 'Buổi tập dài' END,
       x.started_at, x.started_at
FROM _seed_users s
CROSS JOIN _seed_cfg c
CROSS JOIN generate_series(0, 29) AS dd(k)
CROSS JOIN LATERAL (SELECT c.today - dd.k AS local_date) d
CROSS JOIN LATERAL (
    SELECT (ARRAY['WALK_BRISK','RUN_8KMH','CYCLING_MODERATE','SWIM_GENERAL','YOGA_HATHA','BADMINTON',
                  'WEIGHT_TRAINING','SOCCER','JOGGING','HIIT','WALK_BRISK','WALK_BRISK'])
             [1 + abs(hashtext(s.user_id::text || d.local_date::text || 'a')) % 12] AS code
) pick
JOIN activity_types a ON a.code = pick.code
CROSS JOIN LATERAL (
    SELECT 20 + (abs(hashtext(s.user_id::text || d.local_date::text || 'du')) % 8) * 10 AS dur,
           CASE WHEN abs(hashtext(s.user_id::text || d.local_date::text || 'sr')) % 4 = 0 THEN 'HEALTH_CONNECT' ELSE 'MANUAL' END AS src,
           (d.local_date + time '17:00' + make_interval(mins => abs(hashtext(s.user_id::text || d.local_date::text || 'st')) % 90))
             AT TIME ZONE 'Asia/Ho_Chi_Minh' AS started_at
) x
WHERE dd.k >= s.lapsed_days
  AND x.started_at + make_interval(mins => x.dur) <= now()
  AND abs(hashtext(s.user_id::text || d.local_date::text || 'act')) % 100 < (35 * s.act / 100 + 8)
ON CONFLICT (user_id, client_uuid) DO NOTHING;

-- 3f. Tổng hợp ngày (daily_summaries) tính từ các log ở trên
INSERT INTO daily_summaries (
    user_id, summary_date, calories_consumed, target_calories, protein_g, carbs_g, fat_g, sugar_g, fiber_g,
    water_ml, target_water_ml, calories_burned, steps, weight_kg,
    is_goal_achieved, is_sugar_exceeded, is_protein_exceeded, meals_logged_count, created_at, updated_at)
SELECT s.user_id, d.summary_date,
       round(COALESCE(f.kcal, 0))::int,
       round(s.daily_calorie_goal)::int,
       COALESCE(f.protein, 0), COALESCE(f.carbs, 0), COALESCE(f.fat, 0), COALESCE(f.sugar, 0), COALESCE(f.fiber, 0),
       COALESCE(w.ml, 0),
       round(s.water_liters * 1000)::int,
       round(COALESCE(a.burned, 0))::int,
       3000 + abs(hashtext(s.user_id::text || d.summary_date::text || 'steps')) % 9000 + COALESCE(a.mins, 0) * 40,
       wl.weight_kg,
       COALESCE(f.kcal, 0) BETWEEN s.daily_calorie_goal * 0.85 AND s.daily_calorie_goal * 1.05,
       COALESCE(f.sugar, 0) > 50,
       COALESCE(f.protein, 0) > s.daily_calorie_goal * 0.35 / 4,
       COALESCE(f.meals, 0),
       (d.summary_date + time '23:00') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       (d.summary_date + time '23:00') AT TIME ZONE 'Asia/Ho_Chi_Minh'
FROM _seed_users s
JOIN LATERAL (
    SELECT DISTINCT x.logged_date AS summary_date FROM (
        SELECT logged_date FROM user_food_logs WHERE user_id = s.user_id AND deleted_at IS NULL
        UNION SELECT logged_date FROM water_logs WHERE user_id = s.user_id AND deleted_at IS NULL) x
) d ON TRUE
LEFT JOIN LATERAL (
    SELECT sum(calories) AS kcal, sum(protein_g) AS protein, sum(carbs_g) AS carbs, sum(fat_g) AS fat,
           sum(sugar_g) AS sugar, sum(fiber_g) AS fiber, count(DISTINCT meal_type) AS meals
    FROM user_food_logs WHERE user_id = s.user_id AND logged_date = d.summary_date AND deleted_at IS NULL) f ON TRUE
LEFT JOIN LATERAL (
    SELECT sum(amount_ml)::int AS ml FROM water_logs
    WHERE user_id = s.user_id AND logged_date = d.summary_date AND deleted_at IS NULL) w ON TRUE
LEFT JOIN LATERAL (
    SELECT sum(calories_burned) AS burned, sum(duration_min) AS mins FROM activity_logs
    WHERE user_id = s.user_id AND deleted_at IS NULL
      AND (started_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = d.summary_date) a ON TRUE
LEFT JOIN LATERAL (
    SELECT weight_kg FROM weight_logs
    WHERE user_id = s.user_id AND deleted_at IS NULL
      AND (logged_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = d.summary_date LIMIT 1) wl ON TRUE
ON CONFLICT (user_id, summary_date) DO NOTHING;

-- ============================================================================
-- 4. BARCODE: hàng đợi mã vạch tra cứu thất bại
--    Không thêm món ăn nào ngoài 167 món danh mục V2 (bỏ món OFF, món người dùng tự
--    tạo, món bị ẩn, đề xuất món). Vì vậy không có dòng RESOLVED (cần trỏ tới một món).
-- ============================================================================
-- Mã vạch tra cứu thất bại (hàng đợi xử lý ở trang Món ăn / Mã vạch)
INSERT INTO barcode_lookup_failures (barcode, miss_count, first_seen_at, last_seen_at, status, food_id)
VALUES
('8934673999001', 14, now() - interval '20 days', now() - interval '2 hours',  'OPEN', NULL),
('8936036020013', 9,  now() - interval '15 days', now() - interval '1 day',    'OPEN', NULL),
('8935001810122', 6,  now() - interval '12 days', now() - interval '3 days',   'OPEN', NULL),
('4902430781234', 4,  now() - interval '8 days',  now() - interval '5 days',   'OPEN', NULL),
('0000000000017', 2,  now() - interval '25 days', now() - interval '24 days',  'IGNORED', NULL)
ON CONFLICT (barcode) DO NOTHING;

-- ============================================================================
-- 5. GAME: cài đặt bạn bè, kết bạn, streak, huy hiệu, điểm, điều chỉnh của admin
-- ============================================================================
INSERT INTO user_game_settings (user_id, friend_code, discoverable, share_streak, share_points, share_steps, created_at, updated_at)
SELECT s.user_id, upper(substr(md5('fc:' || s.user_id::text), 1, 8)),
       TRUE, TRUE, abs(hashtext(s.user_id::text)) % 7 <> 0, abs(hashtext(s.user_id::text)) % 5 <> 0, now(), now()
FROM _seed_users s
ON CONFLICT (user_id) DO NOTHING;

-- Quan hệ bạn bè (mỗi cặp chỉ một dòng)
INSERT INTO friendships (requester_id, addressee_id, status, created_at, responded_at, updated_at)
SELECT ('a0000000-0000-0000-0000-' || lpad(v.a::text, 12, '0'))::uuid,
       ('a0000000-0000-0000-0000-' || lpad(v.b::text, 12, '0'))::uuid,
       v.status, now() - make_interval(days => v.days),
       CASE WHEN v.status <> 'PENDING' THEN now() - make_interval(days => GREATEST(v.days - 1, 0)) END,
       now() - make_interval(days => GREATEST(v.days - 1, 0))
FROM (VALUES
 (3,4,'ACCEPTED',40),(3,5,'ACCEPTED',38),(3,6,'ACCEPTED',30),(4,5,'ACCEPTED',35),(4,7,'ACCEPTED',28),
 (5,8,'ACCEPTED',25),(6,9,'ACCEPTED',22),(7,10,'ACCEPTED',21),(8,9,'ACCEPTED',20),(9,10,'ACCEPTED',18),
 (10,11,'ACCEPTED',16),(11,12,'ACCEPTED',15),(12,13,'ACCEPTED',14),(13,14,'ACCEPTED',12),(14,15,'ACCEPTED',11),
 (15,16,'ACCEPTED',10),(16,17,'ACCEPTED',9),(17,18,'ACCEPTED',8),
 (19,3,'PENDING',2),(20,4,'PENDING',1),(21,5,'PENDING',3),(22,6,'PENDING',1),
 (23,3,'DECLINED',6),(24,5,'DECLINED',5)
) AS v(a, b, status, days)
ON CONFLICT DO NOTHING;

-- Streak: current/longest theo mức chăm chỉ; chuỗi còn sống nếu hoàn thành hôm nay/hôm qua
INSERT INTO streaks (user_id, current_streak, longest_streak, last_completed_date, updated_at)
SELECT s.user_id,
       cur.n,
       cur.n + CASE WHEN s.act >= 75 THEN abs(hashtext(s.user_id::text)) % 25 ELSE abs(hashtext(s.user_id::text)) % 6 END,
       CASE WHEN cur.n > 0 THEN c.today - (abs(hashtext(s.user_id::text || 'lc')) % 2) END,
       now()
FROM _seed_users s, _seed_cfg c
CROSS JOIN LATERAL (
    SELECT CASE WHEN s.lapsed_days > 0 THEN 0
                WHEN s.act >= 95 THEN 8 + abs(hashtext(s.user_id::text || 'cs')) % 25
                WHEN s.act >= 75 THEN 3 + abs(hashtext(s.user_id::text || 'cs')) % 9
                WHEN s.act >= 50 THEN 1 + abs(hashtext(s.user_id::text || 'cs')) % 4
                ELSE abs(hashtext(s.user_id::text || 'cs')) % 2 END AS n
) cur
ON CONFLICT (user_id) DO NOTHING;

-- 5a. Huy hiệu theo đúng quy tắc (trừ TOTAL_POINTS vì phụ thuộc tổng điểm)
INSERT INTO user_badges (user_id, badge_id, earned_at)
SELECT s.user_id, b.id,
       GREATEST(u.created_at + interval '1 day', now() - make_interval(days => abs(hashtext(s.user_id::text || b.id::text)) % 28, hours => abs(hashtext(b.id::text)) % 20))
FROM _seed_users s
JOIN users u ON u.id = s.user_id
JOIN badges b ON b.active AND b.rule_type <> 'TOTAL_POINTS'
LEFT JOIN streaks st ON st.user_id = s.user_id
WHERE CASE b.rule_type
  WHEN 'FIRST_LOG'            THEN EXISTS (SELECT 1 FROM user_food_logs l WHERE l.user_id = s.user_id)
  WHEN 'STREAK_DAYS'          THEN COALESCE(st.longest_streak, 0) >= b.threshold
  WHEN 'FRIENDS_COUNT'        THEN (SELECT count(*) FROM friendships f WHERE f.status = 'ACCEPTED' AND s.user_id IN (f.requester_id, f.addressee_id)) >= b.threshold
  WHEN 'MEALS_LOGGED'         THEN (SELECT count(*) FROM user_food_logs l WHERE l.user_id = s.user_id AND l.deleted_at IS NULL) >= b.threshold
  WHEN 'WATER_GOAL_DAYS'      THEN (SELECT count(*) FROM daily_summaries d WHERE d.user_id = s.user_id AND d.target_water_ml IS NOT NULL AND d.water_ml >= d.target_water_ml) >= b.threshold
  WHEN 'CALORIE_GOAL_DAYS'    THEN (SELECT count(*) FROM daily_summaries d WHERE d.user_id = s.user_id AND d.is_goal_achieved) >= b.threshold
  WHEN 'WORKOUTS_LOGGED'      THEN (SELECT count(*) FROM activity_logs a WHERE a.user_id = s.user_id AND a.deleted_at IS NULL) >= b.threshold
  WHEN 'ACTIVE_MINUTES_TOTAL' THEN (SELECT COALESCE(sum(duration_min), 0) FROM activity_logs a WHERE a.user_id = s.user_id AND a.deleted_at IS NULL) >= b.threshold
  WHEN 'WEIGHT_LOGS_COUNT'    THEN (SELECT count(*) FROM weight_logs w WHERE w.user_id = s.user_id AND w.deleted_at IS NULL) >= b.threshold
  WHEN 'MEAL_PLANS_CREATED'   THEN FALSE   -- bổ sung sau khi tạo meal_plans (mục 7)
  ELSE FALSE END
ON CONFLICT (user_id, badge_id) DO NOTHING;

-- Điểm thưởng cho huy hiệu
INSERT INTO point_transactions (user_id, points, source_type, source_id, occurred_at)
SELECT ub.user_id, b.points, 'BADGE', ub.badge_id, ub.earned_at
FROM user_badges ub JOIN badges b ON b.id = ub.badge_id
WHERE b.points > 0
ON CONFLICT (user_id, source_type, source_id) DO NOTHING;

-- Huy hiệu "Cột mốc 100 điểm" (dựa trên tổng điểm hiện có)
INSERT INTO user_badges (user_id, badge_id, earned_at)
SELECT t.user_id, b.id, now() - make_interval(days => abs(hashtext(t.user_id::text)) % 10)
FROM (SELECT user_id, sum(points) AS total FROM point_transactions GROUP BY user_id) t
JOIN badges b ON b.rule_type = 'TOTAL_POINTS' AND b.active AND t.total >= b.threshold
ON CONFLICT (user_id, badge_id) DO NOTHING;

INSERT INTO point_transactions (user_id, points, source_type, source_id, occurred_at)
SELECT ub.user_id, b.points, 'BADGE', ub.badge_id, ub.earned_at
FROM user_badges ub JOIN badges b ON b.id = ub.badge_id AND b.rule_type = 'TOTAL_POINTS' AND b.points > 0
ON CONFLICT (user_id, source_type, source_id) DO NOTHING;

-- 5b. Điều chỉnh điểm / streak bởi admin (panel "Game" trong User detail) + audit
INSERT INTO game_adjustments (id, user_id, actor_id, kind, points_delta, date_from, date_to, reset_longest, reason,
                              client_request_id, request_hash, before_state, after_state, created_at)
SELECT v.id::uuid, ('a0000000-0000-0000-0000-' || lpad(v.u::text, 12, '0'))::uuid,
       'a0000000-0000-0000-0000-000000000001'::uuid, v.kind, v.delta,
       CASE WHEN v.kind <> 'POINTS' THEN c.today - v.d_from END,
       CASE WHEN v.kind <> 'POINTS' THEN c.today - v.d_to END,
       FALSE, v.reason, md5(v.id || ':req')::uuid, md5(v.id || ':a') || md5(v.id || ':b'),
       v.before_state::jsonb, v.after_state::jsonb, now() - make_interval(days => v.ago)
FROM _seed_cfg c, (VALUES
 ('12000000-0000-0000-0000-000000000001', 3,  'POINTS',        50,   0, 0, 'Thưởng điểm do báo lỗi ghi nhận bữa ăn',                  '{"allTime":120}', '{"allTime":170}', 12),
 ('12000000-0000-0000-0000-000000000002', 5,  'POINTS',        -20,  0, 0, 'Trừ điểm do ghi nhận trùng lặp (gian lận điểm)',          '{"allTime":210}', '{"allTime":190}', 9),
 ('12000000-0000-0000-0000-000000000003', 4,  'STREAK_GRANT',  NULL, 4, 3, 'Bù streak do lỗi đồng bộ ngoại tuyến ngày 3-4 trước',     '{"current":2,"longest":9}', '{"current":6,"longest":9}', 3),
 ('12000000-0000-0000-0000-000000000004', 7,  'STREAK_REVOKE', NULL, 2, 2, 'Thu hồi ngày ghi nhận không hợp lệ',                      '{"current":5,"longest":8}', '{"current":2,"longest":8}', 2)
) AS v(id, u, kind, delta, d_from, d_to, reason, before_state, after_state, ago)
ON CONFLICT (id) DO NOTHING;

INSERT INTO point_transactions (user_id, points, source_type, source_id, occurred_at)
SELECT user_id, points_delta, 'ADMIN_ADJUSTMENT', id, created_at
FROM game_adjustments WHERE kind = 'POINTS'
ON CONFLICT (user_id, source_type, source_id) DO NOTHING;

INSERT INTO streak_day_overrides (user_id, local_date, kind, adjustment_id, created_at)
SELECT g.user_id, d::date, CASE g.kind WHEN 'STREAK_GRANT' THEN 'GRANT' ELSE 'REVOKE' END, g.id, g.created_at
FROM game_adjustments g, generate_series(g.date_from, g.date_to, interval '1 day') AS d
WHERE g.kind IN ('STREAK_GRANT', 'STREAK_REVOKE')
ON CONFLICT DO NOTHING;

-- ============================================================================
-- 6. NOTIFICATIONS: mẫu, chiến dịch (đủ mọi trạng thái), thông báo trong app
--    template id: 13000000-...  | campaign id: 14000000-...
-- ============================================================================
INSERT INTO notification_templates (id, code, name, description, title_vi, body_vi, title_en, body_en,
                                    push_title_vi, push_body_vi, push_title_en, push_body_en, deep_link,
                                    active, version, created_by, updated_by, created_at, updated_at)
VALUES
('13000000-0000-0000-0000-000000000001', 'WELCOME_NEW_USER', 'Chào mừng người dùng mới', 'Gửi cho người dùng vừa hoàn tất hồ sơ',
 'Chào mừng {{name}} đến với Kallo!', 'Hãy ghi lại bữa ăn đầu tiên để Kallo bắt đầu theo dõi calo cho bạn nhé.',
 'Welcome to Kallo, {{name}}!', 'Log your first meal so Kallo can start tracking your calories.',
 'Chào mừng bạn đến Kallo', 'Ghi bữa ăn đầu tiên ngay hôm nay.', 'Welcome to Kallo', 'Log your first meal today.',
 'kallo://diary/add', TRUE, 2, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', now() - interval '90 days', now() - interval '30 days'),
('13000000-0000-0000-0000-000000000002', 'STREAK_ENCOURAGE', 'Khích lệ duy trì streak', 'Nhắc người dùng sắp mất chuỗi ngày',
 'Giữ vững chuỗi {{streak}} ngày!', 'Bạn đang có chuỗi {{streak}} ngày liên tiếp. Ghi nhật ký hôm nay để không bị gián đoạn.',
 'Keep your {{streak}}-day streak!', 'You are on a {{streak}}-day streak. Log today to keep it going.',
 'Đừng để mất chuỗi {{streak}} ngày', 'Ghi nhật ký hôm nay để giữ streak.', NULL, NULL,
 'kallo://home', TRUE, 1, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', now() - interval '80 days', now() - interval '80 days'),
('13000000-0000-0000-0000-000000000003', 'NEW_FEATURE_AI_PHOTO', 'Ra mắt nhận diện món ăn bằng ảnh', 'Giới thiệu tính năng AI nhận diện món Việt',
 'Chụp ảnh món ăn, Kallo tính calo giúp bạn', 'Tính năng nhận diện 67 món Việt Nam bằng ảnh đã sẵn sàng. Thử ngay!',
 'Snap a photo, Kallo counts the calories', 'Recognition for 67 Vietnamese dishes is now available. Try it!',
 'Nhận diện món ăn bằng ảnh', 'Chụp ảnh – nhận calo trong vài giây.', 'AI food recognition', 'Snap a photo to get calories in seconds.',
 'kallo://diary/camera', TRUE, 3, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000002', now() - interval '45 days', now() - interval '10 days'),
('13000000-0000-0000-0000-000000000004', 'WEEKLY_DIGEST', 'Báo cáo tuần', 'Tóm tắt calo, nước và vận động trong tuần',
 'Tuần này của bạn, {{name}}', 'Trung bình {{avg_kcal}} kcal/ngày. Tiếp tục phát huy nhé!',
 'Your week, {{name}}', 'Average {{avg_kcal}} kcal/day. Keep it up!',
 NULL, NULL, NULL, NULL, 'kallo://reports/weekly', TRUE, 1, 'a0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000002', now() - interval '35 days', now() - interval '35 days'),
('13000000-0000-0000-0000-000000000005', 'MAINTENANCE_NOTICE', 'Thông báo bảo trì hệ thống', 'Báo trước thời gian bảo trì',
 'Bảo trì hệ thống lúc {{time}}', 'Kallo sẽ tạm ngưng khoảng 30 phút để nâng cấp. Dữ liệu của bạn được bảo toàn.',
 'Maintenance at {{time}}', 'Kallo will be unavailable for about 30 minutes. Your data is safe.',
 'Bảo trì hệ thống', 'Tạm ngưng khoảng 30 phút lúc {{time}}.', NULL, NULL, NULL, TRUE, 1, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', now() - interval '25 days', now() - interval '25 days'),
('13000000-0000-0000-0000-000000000006', 'MEAL_LOG_REMINDER_OLD', 'Nhắc ghi bữa ăn (cũ)', 'Mẫu cũ – đã thay bằng nhắc nhở thông minh trong app',
 'Bạn chưa ghi bữa {{meal}}', 'Dành 10 giây ghi lại bữa {{meal}} để theo dõi calo chính xác hơn.',
 NULL, NULL, NULL, NULL, NULL, NULL, 'kallo://diary/add', FALSE, 4, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000002', now() - interval '120 days', now() - interval '60 days')
ON CONFLICT (id) DO NOTHING;

INSERT INTO notification_campaigns (
    id, client_request_id, request_hash, template_id, name, status, audience_filter, variables,
    title_vi, body_vi, title_en, body_en, push_title_vi, push_body_vi, push_title_en, push_body_en, deep_link,
    scheduled_at, started_at, completed_at, cancelled_at, cancel_reason, reason,
    estimated_users, failure_summary, version, created_by, updated_by, cancelled_by, created_at, updated_at)
VALUES
-- Đã hoàn tất (broadcast)
('14000000-0000-0000-0000-000000000001', '15000000-0000-0000-0000-000000000001', md5('c1') || md5('c1b'), '13000000-0000-0000-0000-000000000003',
 'Ra mắt AI nhận diện món ăn', 'COMPLETED', '{"scope":"ALL","platforms":[],"appVersions":[],"goals":[]}', '{}',
 'Chụp ảnh món ăn, Kallo tính calo giúp bạn', 'Tính năng nhận diện 67 món Việt Nam bằng ảnh đã sẵn sàng. Thử ngay!',
 'Snap a photo, Kallo counts the calories', 'Recognition for 67 Vietnamese dishes is now available. Try it!',
 'Nhận diện món ăn bằng ảnh', 'Chụp ảnh – nhận calo trong vài giây.', NULL, NULL, 'kallo://diary/camera',
 NULL, now() - interval '10 days', now() - interval '10 days' + interval '2 minutes', NULL, NULL, 'Thông báo ra mắt tính năng AI',
 24, NULL, 3, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', NULL, now() - interval '11 days', now() - interval '10 days'),
-- Hoàn tất một phần lỗi (nhắm theo mục tiêu giảm cân)
('14000000-0000-0000-0000-000000000002', '15000000-0000-0000-0000-000000000002', md5('c2') || md5('c2b'), '13000000-0000-0000-0000-000000000002',
 'Khích lệ nhóm giảm cân – tuần 2', 'PARTIAL_FAILED', '{"scope":"SEGMENT","platforms":[],"appVersions":[],"goals":["LOSE_WEIGHT"]}', '{"streak":"7"}',
 'Giữ vững chuỗi 7 ngày!', 'Bạn đang có chuỗi 7 ngày liên tiếp. Ghi nhật ký hôm nay để không bị gián đoạn.',
 NULL, NULL, 'Đừng để mất chuỗi 7 ngày', 'Ghi nhật ký hôm nay để giữ streak.', NULL, NULL, 'kallo://home',
 NULL, now() - interval '6 days', now() - interval '6 days' + interval '3 minutes', NULL, NULL, 'Tăng tương tác nhóm giảm cân',
 13, '3 thiết bị trả về lỗi UNREGISTERED (token hết hạn).', 3, 'a0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000002', NULL, now() - interval '7 days', now() - interval '6 days'),
-- Hoàn tất (theo nền tảng Android, phiên bản cũ)
('14000000-0000-0000-0000-000000000003', '15000000-0000-0000-0000-000000000003', md5('c3') || md5('c3b'), NULL,
 'Yêu cầu cập nhật Kallo 1.4', 'COMPLETED', '{"scope":"SEGMENT","platforms":["ANDROID"],"appVersions":["1.3.9","1.4.0"],"goals":[]}', '{}',
 'Cập nhật Kallo phiên bản mới', 'Phiên bản 1.4 có nhiều cải tiến và sửa lỗi đồng bộ. Cập nhật ngay trên Google Play.',
 NULL, NULL, 'Có bản cập nhật mới', 'Cập nhật Kallo 1.4 để dùng tính năng mới.', NULL, NULL, 'https://play.google.com/store/apps/details?id=vn.kallo',
 NULL, now() - interval '4 days', now() - interval '4 days' + interval '1 minute', NULL, NULL, 'Nhắc cập nhật ứng dụng',
 6, NULL, 3, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', NULL, now() - interval '5 days', now() - interval '4 days'),
-- Đã lên lịch
('14000000-0000-0000-0000-000000000004', '15000000-0000-0000-0000-000000000004', md5('c4') || md5('c4b'), '13000000-0000-0000-0000-000000000004',
 'Báo cáo tuần – gửi sáng thứ Hai', 'SCHEDULED', '{"scope":"ALL","platforms":[],"appVersions":[],"goals":[]}', '{"avg_kcal":"1850"}',
 'Tuần này của bạn', 'Trung bình 1850 kcal/ngày. Tiếp tục phát huy nhé!',
 NULL, NULL, NULL, NULL, NULL, NULL, 'kallo://reports/weekly',
 now() + interval '2 days', NULL, NULL, NULL, NULL, 'Gửi báo cáo tuần định kỳ',
 24, NULL, 2, 'a0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000002', NULL, now() - interval '1 day', now() - interval '1 day'),
-- Bản nháp
('14000000-0000-0000-0000-000000000005', '15000000-0000-0000-0000-000000000005', md5('c5') || md5('c5b'), '13000000-0000-0000-0000-000000000005',
 'Bảo trì cuối tuần', 'DRAFT', '{"scope":"ALL","platforms":[],"appVersions":[],"goals":[]}', '{"time":"02:00 Chủ nhật"}',
 'Bảo trì hệ thống lúc 02:00 Chủ nhật', 'Kallo sẽ tạm ngưng khoảng 30 phút để nâng cấp. Dữ liệu của bạn được bảo toàn.',
 NULL, NULL, 'Bảo trì hệ thống', 'Tạm ngưng khoảng 30 phút lúc 02:00 Chủ nhật.', NULL, NULL, NULL,
 NULL, NULL, NULL, NULL, NULL, NULL,
 24, NULL, 0, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', NULL, now() - interval '3 hours', now() - interval '3 hours'),
-- Đã hủy
('14000000-0000-0000-0000-000000000006', '15000000-0000-0000-0000-000000000006', md5('c6') || md5('c6b'), NULL,
 'Khuyến mãi Premium (hủy)', 'CANCELLED', '{"scope":"SEGMENT","platforms":["IOS"],"appVersions":[],"goals":["GAIN_WEIGHT"]}', '{}',
 'Ưu đãi Kallo Premium', 'Giảm 30% gói năm cho người dùng iOS.', NULL, NULL, NULL, NULL, NULL, NULL, NULL,
 now() + interval '1 day', NULL, NULL, now() - interval '12 hours', 'Chưa chốt chương trình khuyến mãi', 'Khuyến mãi thử nghiệm',
 5, NULL, 3, 'a0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', now() - interval '2 days', now() - interval '12 hours'),
-- Thất bại
('14000000-0000-0000-0000-000000000007', '15000000-0000-0000-0000-000000000007', md5('c7') || md5('c7b'), NULL,
 'Thông báo sự cố đồng bộ', 'FAILED', '{"scope":"ALL","platforms":[],"appVersions":[],"goals":[]}', '{}',
 'Sự cố đồng bộ dữ liệu', 'Một số dữ liệu có thể chậm đồng bộ. Chúng tôi đang khắc phục.', NULL, NULL, NULL, NULL, NULL, NULL, NULL,
 NULL, now() - interval '20 days', now() - interval '20 days' + interval '1 minute', NULL, NULL, 'Thông báo sự cố',
 24, 'FCM trả về lỗi xác thực dịch vụ (SENDER_ID_MISMATCH).', 3, 'a0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', NULL, now() - interval '21 days', now() - interval '20 days')
ON CONFLICT (id) DO NOTHING;

-- 6a. Thông báo trong app phát sinh từ chiến dịch đã gửi (dedupe_key = 'campaign:<id>')
INSERT INTO notifications (user_id, type, title, body, data, dedupe_key, is_read, read_at, pushed_at, created_at)
SELECT u.id, 'SYSTEM', c.title_vi, c.body_vi,
       jsonb_build_object('campaignId', c.id, 'deepLink', c.deep_link),
       'campaign:' || c.id, r.is_read,
       CASE WHEN r.is_read THEN c.started_at + interval '1 hour' * (1 + abs(hashtext(u.id::text)) % 20) END,
       CASE WHEN dt.user_id IS NOT NULL AND NOT (c.status = 'PARTIAL_FAILED' AND abs(hashtext(u.id::text)) % 5 = 0) THEN c.started_at + interval '20 seconds' END,
       c.started_at
FROM notification_campaigns c
JOIN users u ON u.role = 'USER' AND u.status = 'ACTIVE' AND u.email_verified AND u.id::text LIKE 'a0000000-%'
LEFT JOIN device_tokens dt ON dt.user_id = u.id
CROSS JOIN LATERAL (SELECT abs(hashtext(u.id::text || c.id::text)) % 100 < 55 AS is_read) r
WHERE c.id::text LIKE '14000000-%' AND c.status IN ('COMPLETED', 'PARTIAL_FAILED')
  AND (c.audience_filter->>'scope' = 'ALL'
       OR (c.audience_filter->'goals' ? 'LOSE_WEIGHT' AND EXISTS (SELECT 1 FROM user_health_profiles p WHERE p.user_id = u.id AND p.goal_type = 'LOSE_WEIGHT'))
       OR (c.audience_filter->'platforms' ? 'ANDROID' AND dt.platform = 'ANDROID' AND dt.app_version IN ('1.3.9', '1.4.0')))
ON CONFLICT DO NOTHING;

-- Số liệu chiến dịch khớp với thông báo thực tế
UPDATE notification_campaigns c
SET targeted_users   = a.n,
    delivered_in_app = a.n,
    push_dispatched  = a.pushed,
    failed_count     = CASE WHEN c.status = 'PARTIAL_FAILED' THEN a.n - a.pushed ELSE c.failed_count END,
    estimated_users  = GREATEST(c.estimated_users, a.n)
FROM (SELECT dedupe_key, count(*) AS n, count(pushed_at) AS pushed
      FROM notifications WHERE dedupe_key LIKE 'campaign:14000000-%' GROUP BY dedupe_key) a
WHERE a.dedupe_key = 'campaign:' || c.id;

UPDATE notification_campaigns
SET targeted_users = estimated_users, failed_count = estimated_users
WHERE status = 'FAILED' AND targeted_users = 0 AND id::text LIKE '14000000-%';

-- 6b. Thông báo cá nhân hóa (chuông thông báo trong app)
INSERT INTO notifications (user_id, type, title, body, data, dedupe_key, is_read, read_at, pushed_at, created_at)
SELECT s.user_id, n.type, n.title, n.body, n.data::jsonb,
       n.type || ':' || s.user_id::text || ':' || n.k,
       abs(hashtext(s.user_id::text || n.k)) % 3 = 0,
       CASE WHEN abs(hashtext(s.user_id::text || n.k)) % 3 = 0 THEN now() - make_interval(hours => n.hrs - 1) END,
       now() - make_interval(hours => n.hrs),
       now() - make_interval(hours => n.hrs)
FROM _seed_users s
CROSS JOIN (VALUES
 ('wr1', 'WATER_REMINDER', 'Đến giờ uống nước rồi!', 'Bạn mới uống được một nửa mục tiêu nước hôm nay.', '{}', 30),
 ('mr1', 'MEAL_REMINDER', 'Bạn chưa ghi bữa trưa', 'Dành 10 giây ghi lại bữa trưa của bạn nhé.', '{"mealType":"LUNCH"}', 52),
 ('co1', 'CALORIE_OVER', 'Bạn đã vượt mục tiêu calo', 'Hôm nay bạn đã nạp vượt 100% mục tiêu calo.', '{"thresholdPct":100}', 76),
 ('be1', 'BADGE_EARNED', 'Bạn nhận được huy hiệu mới', 'Chúc mừng! Bạn vừa đạt huy hiệu "Bước đầu tiên".', '{"badgeName":"Bước đầu tiên"}', 100)
) AS n(k, type, title, body, data, hrs)
WHERE s.lapsed_days = 0 AND abs(hashtext(s.user_id::text || n.k)) % 100 < 70
ON CONFLICT DO NOTHING;

INSERT INTO notifications (user_id, type, title, body, data, dedupe_key, is_read, pushed_at, created_at)
SELECT f.addressee_id, 'FRIEND_REQUEST', 'Lời mời kết bạn mới', r.display_name || ' đã gửi lời mời kết bạn.',
       jsonb_build_object('friendshipId', f.id, 'requesterId', f.requester_id), 'FRIEND_REQUEST:' || f.id, FALSE, f.created_at, f.created_at
FROM friendships f JOIN users r ON r.id = f.requester_id
WHERE f.status = 'PENDING'
ON CONFLICT DO NOTHING;

-- ============================================================================
-- 7. MEAL PLANS (+ huy hiệu "Đầu bếp có kế hoạch")
-- ============================================================================
INSERT INTO meal_plans (id, user_id, name, description, type, plan_date, days_count, status, target_calories,
                        total_calories, total_protein_g, total_carbs_g, total_fat_g, total_sugar_g, total_fiber_g,
                        estimated_cost_vnd, max_budget_vnd, preference_match_score, applied_at, applied_date, created_at, updated_at)
SELECT md5('mp:' || s.user_id::text)::uuid, s.user_id,
       'Thực đơn giảm cân 1 ngày', 'Gợi ý theo mục tiêu calo và dị ứng', 'DAILY',
       c.today - 1, 1,
       CASE abs(hashtext(s.user_id::text)) % 3 WHEN 0 THEN 'APPLIED' WHEN 1 THEN 'SAVED' ELSE 'DRAFT' END,
       round(s.daily_calorie_goal)::int, 0, 0, 0, 0, 0, 0, 0, 150000, 0.80,
       NULL, NULL, now() - interval '2 days', now() - interval '2 days'
FROM _seed_users s, _seed_cfg c
WHERE s.act >= 75 AND s.lapsed_days = 0
ON CONFLICT (id) DO NOTHING;

INSERT INTO meal_plan_foods (meal_plan_id, food_id, day_index, meal_date, meal_type, serving_name, serving_grams,
                             serving_multiplier, calories, protein_g, carbs_g, fat_g, sugar_g, fiber_g, estimated_price_vnd)
SELECT mp.id, f.id, 1, mp.plan_date, m.meal_type, f.default_serving_name, f.default_serving_grams, 1.00,
       f.calories_per_serving, f.protein_per_serving, f.carbs_per_serving, f.fat_per_serving,
       f.sugar_per_serving, f.fiber_per_serving, COALESCE(f.reference_price_vnd, 0)
FROM meal_plans mp
CROSS JOIN (VALUES ('BREAKFAST'), ('LUNCH'), ('DINNER')) AS m(meal_type)
JOIN _seed_foods f ON f.meal_type = m.meal_type AND f.rn = 1 + abs(hashtext(mp.id::text || m.meal_type)) % f.cnt
WHERE mp.id IN (SELECT md5('mp:' || user_id::text)::uuid FROM _seed_users)
  AND NOT EXISTS (SELECT 1 FROM meal_plan_foods x WHERE x.meal_plan_id = mp.id);

UPDATE meal_plans mp
SET total_calories = t.kcal, total_protein_g = t.p, total_carbs_g = t.c, total_fat_g = t.f,
    total_sugar_g = t.s, total_fiber_g = t.fi, estimated_cost_vnd = t.price,
    applied_at = CASE WHEN mp.status = 'APPLIED' THEN mp.created_at END,
    applied_date = CASE WHEN mp.status = 'APPLIED' THEN mp.plan_date END
FROM (SELECT meal_plan_id, sum(calories)::int AS kcal, sum(protein_g) AS p, sum(carbs_g) AS c, sum(fat_g) AS f,
             sum(sugar_g) AS s, sum(fiber_g) AS fi, sum(estimated_price_vnd)::int AS price
      FROM meal_plan_foods GROUP BY meal_plan_id) t
WHERE t.meal_plan_id = mp.id AND mp.total_calories = 0;

-- Huy hiệu MEAL_PLANS_CREATED cho người đã có thực đơn
INSERT INTO user_badges (user_id, badge_id, earned_at)
SELECT DISTINCT mp.user_id, b.id, mp.created_at
FROM meal_plans mp JOIN badges b ON b.rule_type = 'MEAL_PLANS_CREATED' AND b.active
WHERE mp.id IN (SELECT md5('mp:' || user_id::text)::uuid FROM _seed_users)
ON CONFLICT (user_id, badge_id) DO NOTHING;

INSERT INTO point_transactions (user_id, points, source_type, source_id, occurred_at)
SELECT ub.user_id, b.points, 'BADGE', ub.badge_id, ub.earned_at
FROM user_badges ub JOIN badges b ON b.id = ub.badge_id AND b.rule_type = 'MEAL_PLANS_CREATED' AND b.points > 0
ON CONFLICT (user_id, source_type, source_id) DO NOTHING;

-- ============================================================================
-- 8. CHAT (vài hội thoại mẫu với trợ lý AI)
-- ============================================================================
INSERT INTO conversations (id, user_id, title, message_count, last_message_at, created_at, updated_at)
SELECT md5('conv:' || u.id::text)::uuid, u.id, 'Tư vấn bữa tối ít calo', 2, now() - interval '1 day' * (1 + abs(hashtext(u.id::text)) % 6),
       now() - interval '1 day' * (1 + abs(hashtext(u.id::text)) % 6), now() - interval '1 day' * (1 + abs(hashtext(u.id::text)) % 6)
FROM users u
WHERE u.id IN ('a0000000-0000-0000-0000-000000000003', 'a0000000-0000-0000-0000-000000000004',
               'a0000000-0000-0000-0000-000000000007', 'a0000000-0000-0000-0000-000000000011')
ON CONFLICT (id) DO NOTHING;

INSERT INTO chat_messages (conversation_id, role, content, status, model_version, prompt_tokens, completion_tokens, latency_ms, created_at)
SELECT c.id, m.role, m.content, 'COMPLETED',
       CASE WHEN m.role = 'ASSISTANT' THEN 'kallo-assistant-v1' END,
       CASE WHEN m.role = 'ASSISTANT' THEN 420 END, CASE WHEN m.role = 'ASSISTANT' THEN 180 END,
       CASE WHEN m.role = 'ASSISTANT' THEN 1800 END,
       c.created_at + make_interval(secs => m.ord * 20)
FROM conversations c
CROSS JOIN (VALUES
 (1, 'USER', 'Tối nay mình nên ăn gì để không vượt quá 500 kcal?'),
 (2, 'ASSISTANT', 'Bạn có thể thử canh chua cá lóc (khoảng 144 kcal) kèm một chén cơm nhỏ và rau luộc. Tổng khoảng 450 kcal, đủ đạm và ít chất béo.')
) AS m(ord, role, content)
WHERE c.id IN (SELECT md5('conv:' || id::text)::uuid FROM users)
  AND NOT EXISTS (SELECT 1 FROM chat_messages x WHERE x.conversation_id = c.id);

-- ============================================================================
-- 9. ADMIN AUDIT LOGS (trang Nhật ký thao tác ở User detail / các panel)
--    Bảng này bất biến (trigger chặn UPDATE/DELETE) nên chỉ INSERT.
-- ============================================================================
INSERT INTO admin_audit_logs (id, actor_id, action, target_type, target_id, target_key, reason, metadata, ip_address, request_id, created_at)
SELECT md5('audit:' || v.k)::uuid,
       ('a0000000-0000-0000-0000-' || lpad(v.actor::text, 12, '0'))::uuid,
       v.action, v.ttype, v.tid::uuid, v.tkey, v.reason, v.meta::jsonb,
       v.ip, 'seed-req-' || lpad(v.k::text, 4, '0'), now() - v.ago
FROM (VALUES
 (1,  1, 'USER_DISABLED',                 'USER',                  'a0000000-0000-0000-0000-000000000030', 'long.huynh@example.com', 'Tài khoản vi phạm điều khoản (spam bạn bè)',        '{"before":{"status":"ACTIVE"},"after":{"status":"DISABLED"}}', '113.161.10.21', interval '60 days'),
 (2,  1, 'ALL_SESSIONS_REVOKED',          'USER',                  'a0000000-0000-0000-0000-000000000030', 'long.huynh@example.com', 'Thu hồi phiên sau khi khóa tài khoản',              '{"revoked":3}', '113.161.10.21', interval '60 days' - interval '1 minute'),
 (3,  2, 'USER_DISABLED',                 'USER',                  'a0000000-0000-0000-0000-000000000031', 'mai.tong@example.com',   'Nghi ngờ tài khoản giả mạo',                         '{"before":{"status":"ACTIVE"},"after":{"status":"DISABLED"}}', '14.232.88.4',   interval '28 days'),
 (4,  1, 'USER_DISABLED',                 'USER',                  'a0000000-0000-0000-0000-000000000032', 'nam.quach@example.com',  'Yêu cầu của người dùng (xóa tài khoản)',             '{"before":{"status":"ACTIVE"},"after":{"status":"DISABLED"}}', '113.161.10.21', interval '14 days'),
 (5,  1, 'USER_ENABLED',                  'USER',                  'a0000000-0000-0000-0000-000000000011', 'khanh.do@example.com',   'Mở khóa sau khi xác minh danh tính',                 '{"before":{"status":"DISABLED"},"after":{"status":"ACTIVE"}}', '113.161.10.21', interval '33 days'),
 (6,  2, 'VERIFICATION_EMAIL_SENT',       'USER',                  'a0000000-0000-0000-0000-000000000027', 'duc.kieu@example.com',   'Người dùng chưa nhận được email xác thực',           '{}', '14.232.88.4',   interval '8 days'),
 (7,  2, 'PASSWORD_RESET_SENT',           'USER',                  'a0000000-0000-0000-0000-000000000015', 'oanh.truong@example.com','Người dùng quên mật khẩu, liên hệ hỗ trợ',          '{}', '14.232.88.4',   interval '12 days'),
 (8,  1, 'SESSION_REVOKED',               'USER',                  'a0000000-0000-0000-0000-000000000005', 'cuong.le@example.com',   'Thiết bị lạ đăng nhập',                              '{"sessionCount":1}', '113.161.10.21', interval '16 days'),
 (9,  1, 'ROLE_CHANGED',                  'USER',                  'a0000000-0000-0000-0000-000000000002', 'moderator@kallo.vn',     'Cấp quyền ADMIN cho kiểm duyệt viên',                '{"before":{"role":"USER"},"after":{"role":"ADMIN"}}', '113.161.10.21', interval '150 days'),
 (10, 1, 'GAME_POINTS_ADJUSTED',          'USER',                  'a0000000-0000-0000-0000-000000000003', 'an.nguyen@example.com',  'Thưởng điểm do báo lỗi ghi nhận bữa ăn',             '{"delta":50}', '113.161.10.21', interval '12 days'),
 (11, 1, 'GAME_POINTS_ADJUSTED',          'USER',                  'a0000000-0000-0000-0000-000000000005', 'cuong.le@example.com',   'Trừ điểm do ghi nhận trùng lặp (gian lận điểm)',     '{"delta":-20}', '113.161.10.21', interval '9 days'),
 (12, 1, 'GAME_STREAK_ADJUSTED',          'USER',                  'a0000000-0000-0000-0000-000000000004', 'binh.tran@example.com',  'Bù streak do lỗi đồng bộ ngoại tuyến',               '{"op":"GRANT_DAYS","days":2}', '113.161.10.21', interval '3 days'),
 (13, 1, 'GAME_STREAK_ADJUSTED',          'USER',                  'a0000000-0000-0000-0000-000000000007', 'em.hoang@example.com',   'Thu hồi ngày ghi nhận không hợp lệ',                 '{"op":"REVOKE_DAYS","days":1}', '113.161.10.21', interval '2 days'),
 (22, 1, 'INGREDIENT_UPDATED',            'INGREDIENT',            '00000000-0000-0000-0000-000000000112', 'CHICKEN_BREAST',         'Cập nhật số liệu theo bảng thành phần thực phẩm VN', '{"before":{"caloriesPer100g":160},"after":{"caloriesPer100g":165}}', '113.161.10.21', interval '22 days'),
 (23, 1, 'INGREDIENT_STATUS_CHANGED',     'INGREDIENT',            '00000000-0000-0000-0000-000000000110', 'PORK_BELLY',             'Tạm ẩn để rà soát dữ liệu',                          '{"before":{"active":true},"after":{"active":false}}', '113.161.10.21', interval '21 days'),
 (24, 1, 'ACTIVITY_TYPE_UPDATED',         'ACTIVITY_TYPE',         'a1000000-0000-0000-0000-000000000001', 'RUN_8KMH',               'Điều chỉnh MET theo Compendium 2011',                '{"before":{"metModerate":8.0},"after":{"metModerate":8.3}}', '113.161.10.21', interval '70 days'),
 (25, 1, 'CHRONIC_CONDITION_UPDATED',     'CHRONIC_CONDITION',     '20000000-0000-0000-0000-000000000001', 'DIABETES_T2',            'Bổ sung mô tả khuyến nghị',                          '{}', '113.161.10.21', interval '50 days'),
 (26, 1, 'BADGE_UPDATED',                 'BADGE',                 'a2000000-0000-0000-0000-000000000001', 'STREAK_DAYS:30',         'Tăng điểm thưởng 40 → 50',                           '{"before":{"points":40},"after":{"points":50}}', '113.161.10.21', interval '40 days'),
 (28, 1, 'BARCODE_STATUS_CHANGED',        'BARCODE_FAILURE',       'a3000000-0000-0000-0000-000000000002', '0000000000017',          'Mã không hợp lệ',                                    '{"before":{"status":"OPEN"},"after":{"status":"IGNORED"}}', '113.161.10.21', interval '24 days'),
 (30, 1, 'NOTIFICATION_TEMPLATE_CREATED', 'NOTIFICATION_TEMPLATE', '13000000-0000-0000-0000-000000000001', 'WELCOME_NEW_USER',      NULL,                                                  '{}', '113.161.10.21', interval '90 days'),
 (31, 2, 'NOTIFICATION_TEMPLATE_UPDATED', 'NOTIFICATION_TEMPLATE', '13000000-0000-0000-0000-000000000003', 'NEW_FEATURE_AI_PHOTO',   'Cập nhật nội dung tiếng Anh',                        '{"changed":["titleEn","bodyEn"]}', '14.232.88.4', interval '10 days'),
 (32, 2, 'NOTIFICATION_TEMPLATE_STATUS_CHANGED','NOTIFICATION_TEMPLATE','13000000-0000-0000-0000-000000000006','MEAL_LOG_REMINDER_OLD','Ngừng dùng mẫu cũ',                                   '{"before":{"active":true},"after":{"active":false}}', '14.232.88.4', interval '60 days'),
 (33, 1, 'NOTIFICATION_CAMPAIGN_CREATED', 'NOTIFICATION_CAMPAIGN','14000000-0000-0000-0000-000000000001', 'Ra mắt AI nhận diện món ăn', NULL,                                          '{}', '113.161.10.21', interval '11 days'),
 (34, 1, 'NOTIFICATION_CAMPAIGN_SENT',    'NOTIFICATION_CAMPAIGN','14000000-0000-0000-0000-000000000001', 'Ra mắt AI nhận diện món ăn', 'Thông báo ra mắt tính năng AI',                   '{"estimatedUsers":24}', '113.161.10.21', interval '10 days'),
 (35, 2, 'NOTIFICATION_CAMPAIGN_SENT',    'NOTIFICATION_CAMPAIGN','14000000-0000-0000-0000-000000000002', 'Khích lệ nhóm giảm cân – tuần 2', 'Tăng tương tác nhóm giảm cân',                '{"estimatedUsers":13}', '14.232.88.4', interval '6 days'),
 (36, 2, 'NOTIFICATION_CAMPAIGN_SCHEDULED','NOTIFICATION_CAMPAIGN','14000000-0000-0000-0000-000000000004','Báo cáo tuần – gửi sáng thứ Hai','Gửi báo cáo tuần định kỳ',                       '{}', '14.232.88.4', interval '1 day'),
 (37, 1, 'NOTIFICATION_CAMPAIGN_CANCELLED','NOTIFICATION_CAMPAIGN','14000000-0000-0000-0000-000000000006','Khuyến mãi Premium (hủy)',  'Chưa chốt chương trình khuyến mãi',                  '{}', '113.161.10.21', interval '12 hours')
) AS v(k, actor, action, ttype, tid, tkey, reason, meta, ip, ago)
WHERE NOT EXISTS (SELECT 1 FROM admin_audit_logs x WHERE x.id = md5('audit:' || v.k)::uuid);

-- ============================================================================
-- KIỂM TRA: nhật ký bữa ăn & thực đơn của dữ liệu seed chỉ được trỏ tới 167 món danh mục.
-- ============================================================================
DO $$
DECLARE bad int;
BEGIN
    SELECT count(*) INTO bad FROM (
        SELECT food_id FROM user_food_logs
         WHERE user_id IN (SELECT user_id FROM _seed_users)
           AND food_id NOT IN (SELECT id FROM _catalog_foods)
        UNION ALL
        SELECT food_id FROM meal_plan_foods
         WHERE meal_plan_id IN (SELECT md5('mp:' || user_id::text)::uuid FROM _seed_users)
           AND food_id NOT IN (SELECT id FROM _catalog_foods)
    ) t;
    IF bad > 0 THEN
        RAISE EXCEPTION 'Seed tham chiếu % dòng tới món ngoài danh mục 167 món', bad;
    END IF;
END $$;

COMMIT;

-- ============================================================================
-- Kiểm tra nhanh sau khi chạy:
--   SELECT role, status, count(*) FROM users GROUP BY 1,2;
--   SELECT count(*) FROM foods;   -- đúng 167 nếu DB chỉ có danh mục V2 + seed này
--   SELECT status, count(*) FROM notification_campaigns GROUP BY 1;
--   SELECT count(*) FROM user_food_logs; SELECT count(*) FROM daily_summaries;
-- ============================================================================
