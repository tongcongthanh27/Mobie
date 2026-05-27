package com.eldercare.model;

import com.eldercare.model.enums.AlertType;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Alert - Entity model cho cảnh báo & SOS (CHỨC NĂNG 5, 6, 7)
 * 
 * Mục đích:
 *   - Chức năng 5: Gửi cảnh báo khẩn cấp đến người giám hộ (SOS)
 *   - Chức năng 6: Gửi vị trí GPS khi SOS
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 * 
 * Database Table: alerts
 * 
 * Quan hệ:
 *   - Alert → Elderly (N-to-1)
 *     * 1 elderly có nhiều alerts
 *   
 *   - Alert → Caregiver (N-to-1)
 *     * 1 caregiver nhận nhiều alerts
 *     * Khi 1 elderly có nhiều caregivers → Tạo multiple alert records
 * 
 * Alert Types (AlertType enum):
 *   - SOS: Nút khẩn cấp (elderly bấm) → Push notification ngay
 *   - CHECK_IN_MISSING: Không check-in cả ngày → Alert lúc ~22h
 *   - MEDICATION_MISSING: Quên uống thuốc → Alert sau 1h deadline
 * 
 * Data Flow:
 *   1. Elderly event (SOS, missed check-in, missed medication)
 *   2. Backend tạo Alert records (một record cho mỗi caregiver)
 *   3. WebSocket broadcast → caregiver(s) nhận realtime
 *   4. Push notification → caregiver nhận notify (offline hoặc online)
 *   5. Caregiver xem alerts + mark as read
 * 
 * Example JSON:
 *   {
 *     "id": 5,
 *     "elderly": { "id": 10, "fullName": "Nguyễn Văn A" },
 *     "caregiver": { "id": 5, "fullName": "Trần Thị B" },
 *     "alertType": "SOS",
 *     "title": "🆘 SOS Khẩn cấp",
 *     "message": "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!",
 *     "latitude": 10.7769,
 *     "longitude": 106.7009,
 *     "isRead": false,
 *     "createdAt": "2024-01-15 14:30:00"
 *   }
 * 
 * @author ElderCare Team
 * @version 1.0
 */
@Entity
@Table(name = "alerts")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Alert {

    /**
     * Primary Key
     * 
     * @Id - Đánh dấu là primary key
     * @GeneratedValue - Auto-increment
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Người cao tuổi tạo alert
     * 
     * Relationship: Many Alerts → One Elderly
     * - Elderly bấm SOS / quên check-in / quên uống → Tạo alert
     * - Foreign key: elderly_id
     * - NotNull: Mỗi alert phải từ 1 elderly
     * 
     * Example: alert.elderly.id = 10 (Nguyễn Văn A)
     */
    @ManyToOne
    @JoinColumn(name = "elderly_id", nullable = false)
    private User elderly;

    /**
     * Người giám hộ nhận alert
     * 
     * Relationship: Many Alerts → One Caregiver
     * - Khi elderly tạo alert → AlertService tạo records cho tất cả caregivers
     * - Foreign key: caregiver_id
     * - NotNull: Mỗi alert phải gửi cho 1 caregiver
     * 
     * Example: alert.caregiver.id = 5 (Trần Thị B)
     * 
     * Multiple Caregivers Example:
     *   Elderly A có 2 caregivers (B, C)
     *   Elderly A bấm SOS → Tạo 2 alert records:
     *     1. Alert(elderly=A, caregiver=B, type=SOS)
     *     2. Alert(elderly=A, caregiver=C, type=SOS)
     */
    @ManyToOne
    @JoinColumn(name = "caregiver_id", nullable = false)
    private User caregiver;

    /**
     * Loại cảnh báo (Alert Type)
     * 
     * @Enumerated(EnumType.STRING) - Lưu enum dưới dạng string trong DB
     * Column: alert_type
     * 
     * AlertType enum values:
     *   - SOS: Nút khẩn cấp
     *     * Gửi: Ngay lập tức (realtime + push)
     *     * Bao gồm: GPS location
     *   
     *   - CHECK_IN_MISSING: Không check-in cả ngày
     *     * Gửi: Lúc ~20:30 (sau deadline 20:00 + grace 30 phút)
     *     * Dùng: DailyCheckinAlertScheduler gửi
     *   
     *   - MEDICATION_MISSING: Quên uống thuốc
     *     * Gửi: Sau 1 giờ quá deadline
     *     * Dùng: MedicationHistoryService.autoMarkMissed()
     * 
     * Example: alertType = AlertType.SOS
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "alert_type", nullable = false)
    private AlertType alertType;

    /**
     * Tiêu đề cảnh báo
     * 
     * Hiển thị trên notification + app
     * Required field
     * 
     * Examples:
     *   - "🆘 SOS Khẩn cấp"
     *   - "⚠ Quên uống thuốc"
     *   - "⚠ Chưa điểm danh hôm nay"
     */
    @Column(nullable = false)
    private String title;

    /**
     * Nội dung cảnh báo (Message body)
     * 
     * Mô tả chi tiết: Chuyện gì xảy ra?
     * Dùng columnDefinition = "TEXT" cho phép text dài
     * Optional field
     * 
     * Examples:
     *   - "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!"
     *   - "Nguyễn Văn A đã bỏ lỡ: Paracetamol"
     *   - "Nguyễn Văn A chưa điểm danh hôm nay."
     * 
     * SOS Message Example:
     *   "Người cao tuổi cần giúp đỡ ngay. Vị trí: 10.7769, 106.7009"
     */
    @Column(columnDefinition = "TEXT")
    private String message;

    /**
     * GPS Latitude - Vị trí elderly khi SOS
     * 
     * Dùng cho Chức năng 6: Gửi vị trí GPS khi SOS
     * BigDecimal: Độ chính xác cao (tránh floating point error)
     * Optional field (nullable)
     * 
     * Example: latitude = 10.7769
     * 
     * Lấy từ:
     *   1. Elderly app (call Geolocation API)
     *   2. Gửi cùng SOS request
     *   3. Backend lưu vào Alert + gửi qua push
     */
    private BigDecimal latitude;

    /**
     * GPS Longitude - Vị trí elderly khi SOS
     * 
     * Dùng cho Chức năng 6: Gửi vị trí GPS khi SOS
     * BigDecimal: Độ chính xác cao
     * Optional field (nullable)
     * 
     * Example: longitude = 106.7009
     * 
     * Caregiver Action:
     *   1. Nhận SOS alert
     *   2. Xem latitude, longitude
     *   3. Hiển thị elderly vị trí trên map
     *   4. Gọi emergency services hoặc kiểm tra trực tiếp
     */
    private BigDecimal longitude;

    /**
     * Cảnh báo đã đọc chưa?
     * 
     * Default: false (khi tạo alert, chưa đọc)
     * Column: is_read
     * 
     * Workflow:
     *   1. Alert tạo → is_read = false
     *   2. Caregiver xem → call markAsRead(alertId)
     *   3. Backend update → is_read = true
     *   4. Badge count giảm
     * 
     * Caregiver UI:
     *   - Unread alerts: Hiển thị bold/khác màu
     *   - Read alerts: Hiển thị normal
     *   - Badge count: Chỉ count is_read = false
     * 
     * Example: isRead = false (chưa đọc)
     */
    @Column(name = "is_read")
    private Boolean isRead = false;

    /**
     * Thời điểm tạo cảnh báo
     * 
     * Auto-set bởi @PrePersist
     * Format: LocalDateTime (ví dụ: 2024-01-15 14:30:00)
     * Column: created_at
     * 
     * Dùng để:
     *   - Hiển thị timestamp trên UI: "2 phút trước"
     *   - Query: Lấy alerts trong 1 tuần
     *   - Audit: Khi nào alert này được tạo?
     */
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /**
     * @PrePersist - Lifecycle callback: Chạy TRƯỚC lần save đầu tiên
     * 
     * Auto-set: createdAt = LocalDateTime.now()
     * 
     * Khi save Alert:
     *   1. Constructor gọi
     *   2. @PrePersist gọi → set createdAt = NOW()
     *   3. DB save
     */
    @PrePersist
    protected void onCreate() {
        // Ghi nhận thời điểm tạo alert
        createdAt = LocalDateTime.now();
    }
}
