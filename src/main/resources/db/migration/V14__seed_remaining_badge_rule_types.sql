-- Seed default badges for the 8 additional BadgeRuleType values so all 11 rule types are present
INSERT INTO badges (name, description, rule_type, threshold, points, active, sort_order)
SELECT v.name, v.description, v.rule_type, v.threshold, v.points, v.active, v.sort_order
FROM (
    VALUES
        ('Người ghi chép chăm chỉ', 'Ghi nhận 10 bữa ăn vào nhật ký dinh dưỡng', 'MEALS_LOGGED', 10, 20, TRUE, 6),
        ('Đủ nước mỗi ngày', 'Hoàn thành mục tiêu uống nước trong 7 ngày', 'WATER_GOAL_DAYS', 7, 30, TRUE, 7),
        ('Cân bằng năng lượng', 'Đạt mục tiêu calo trong 7 ngày', 'CALORIE_GOAL_DAYS', 7, 30, TRUE, 8),
        ('Năng động mỗi ngày', 'Ghi nhận 5 buổi tập luyện thể chất', 'WORKOUTS_LOGGED', 5, 25, TRUE, 9),
        ('Bền bỉ vận động', 'Tích lũy tổng cộng 150 phút vận động', 'ACTIVE_MINUTES_TOTAL', 150, 40, TRUE, 10),
        ('Theo dõi vóc dáng', 'Cập nhật chỉ số cân nặng 5 lần', 'WEIGHT_LOGS_COUNT', 5, 20, TRUE, 11),
        ('Cột mốc 100 điểm', 'Tích lũy tổng cộng 100 điểm thưởng', 'TOTAL_POINTS', 100, 30, TRUE, 12),
        ('Đầu bếp có kế hoạch', 'Tạo thực đơn dinh dưỡng đầu tiên', 'MEAL_PLANS_CREATED', 1, 15, TRUE, 13)
) AS v(name, description, rule_type, threshold, points, active, sort_order)
WHERE NOT EXISTS (
    SELECT 1 FROM badges b
    WHERE b.rule_type = v.rule_type
      AND b.threshold = v.threshold
);
