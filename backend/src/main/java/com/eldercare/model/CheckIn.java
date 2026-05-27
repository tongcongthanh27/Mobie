package com.eldercare.model;

import com.eldercare.model.enums.CheckInType;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * CheckIn - Entity model cho điểm danh hằng ngày (CHỨC NĂNG 7)
 * 
 * Mục đích:
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 *   - Theo dõi: Elderly có sử dụng app hằng ngày không? (Activity tracking)
 *   - Phát hiện: Nếu elderly không check-in cả ngày → DailyCheckinAlertScheduler gửi cảnh báo
 * 
 * Database Table: check_ins
 * 
 * Quan hệ:
 *   - CheckIn → Elderly (N-to-1)
 *     * 1 elderly có nhiều check-ins (mỗi ngày 1 check-in)
 * 
 * Check-in Types (CheckInType enum):
 *   - ACTIVE: Elderly chủ động bấm check-in button ("Tôi khỏe")
 *     * Mỗi ngày chỉ cho phép 1 ACTIVE check-in
 *     * Verify: Elderly vẫn bình thường, có thể dùng app
 *   
 *   - PASSIVE: Hệ thống tự động ghi nhận (khi elderly mở app, có activity)
 *     * Không giới hạn số lượng (hệ thống ghi nhiều lần)
 *     * Track engagement: Elderly có sử dụng app không?
 * 
 * Data Flow:
 *   1. Elderly check-in (ACTIVE) hoặc hệ thống ghi nhận (PASSIVE)
 *   2. Tạo CheckIn record + update elderly_profile (lastCheckinAt, lastActiveAt, location)
 *   3. WebSocket broadcast → elderly & caregivers
 *   4. DailyCheckinAlertScheduler kiểm tra: Elderly có check-in hôm nay không?
 *   5. Nếu không → Gửi cảnh báo lúc ~20:30
 * 
 * Daily Limit:
 *   - ACTIVE: 1 lần/ngày
 *     * Lần đầu hôm nay → OK
 *     * Lần 2+ hôm nay → Error "Bạn đã điểm danh hôm nay rồi"
 *   
 *   - PASSIVE: Không giới hạn
 * 
 * Example JSON:
 *   {
 *     "id": 1,
 *     "elderly": { "id": 10, "fullName": "Nguyễn Văn A" },
 *     "checkInType": "ACTIVE",
 *     "notes": "Feeling good",
 *     "latitude": 10.7769,
 *     "longitude": 106.7009,
 *     "checkedAt": "2024-01-15 10:30:00"
 *   }
 * 
 * @author ElderCare Team
 * @version 1.0
 */
@Entity
@Table(name = "check_ins")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CheckIn {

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
     * Người cao tuổi check-in
     * 
     * Relationship: Many CheckIns → One Elderly
     * - 1 elderly có nhiều check-ins (mỗi ngày 1 check-in)
     * - Foreign key: elderly_id
     * - NotNull: Mỗi check-in phải từ 1 elderly
     * 
     * Example: checkIn.elderly.id = 10 (Nguyễn Văn A)
     */
    @ManyToOne
    @JoinColumn(name = "elderly_id", nullable = false)
    private User elderly;

    /**
     * Loại check-in (Check-in Type)
     * 
     * @Enumerated(EnumType.STRING) - Lưu enum dưới dạng string
     * Column: check_in_type
     * 
     * CheckInType enum values:
     *   - ACTIVE: Elderly chủ động bấm check-in
     *     * Mỗi ngày tối đa 1 lần
     *     * Verify: Elderly bình thường, có thể dùng app
     *     * Example: Elderly bấm "Check-in" button, ghi chú "Feeling good"
     *   
     *   - PASSIVE: Hệ thống tự động ghi nhận
     *     * Không giới hạn số lượng
     *     * Trigger: Khi elderly mở app, có heart rate data, movement sensor, etc.
     *     * Dùng để track engagement
     * 
     * Example: checkInType = CheckInType.ACTIVE
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "check_in_type", nullable = false)
    private CheckInType checkInType;

    /**
     * Thời điểm check-in
     * 
     * Auto-set bởi @PrePersist = LocalDateTime.now()
     * Column: checked_at
     * Format: LocalDateTime (ví dụ: 2024-01-15 10:30:00)
     * 
     * Dùng để:
     *   - Hiển thị trên app: "Lúc 10:30"
     *   - Query: Lấy check-in của hôm nay (checked_at BETWEEN today 00:00 AND today 23:59)
     *   - DailyCheckinAlertScheduler: Kiểm tra elderly có check-in hôm nay không
     */
    @Column(name = "checked_at")
    private LocalDateTime checkedAt;

    /**
     * Ghi chú từ elderly (optional)
     * 
     * Dùng columnDefinition = "TEXT" để cho phép text dài
     * Optional field (nullable)
     * 
     * Elderly có thể ghi chú: "Feeling good", "Bình thường", "Hôm nay khoẻ", etc.
     * Caregiver xem: Biết elderly đang cảm thấy thế nào
     * 
     * Example: notes = "Feeling good today"
     */
    @Column(columnDefinition = "TEXT")
    private String notes;

    /**
     * GPS Latitude - Vị trí elderly khi check-in
     * 
     * BigDecimal: Độ chính xác cao
     * Optional field (nullable)
     * 
     * Elderly app có thể gửi GPS location khi check-in
     * Caregiver xem: Biết elderly đang ở đâu
     * 
     * Example: latitude = 10.7769
     */
    private BigDecimal latitude;

    /**
     * GPS Longitude - Vị trí elderly khi check-in
     * 
     * BigDecimal: Độ chính xác cao
     * Optional field (nullable)
     * 
     * Kết hợp với latitude để xác định vị trí
     * Example: longitude = 106.7009
     */
    private BigDecimal longitude;

    /**
     * @PrePersist - Lifecycle callback: Chạy TRƯỚC lần save đầu tiên
     * 
     * Auto-set: checkedAt = LocalDateTime.now()
     * 
     * Khi save CheckIn:
     *   1. Constructor gọi
     *   2. @PrePersist gọi → set checkedAt = NOW()
     *   3. DB save
     * 
     * Result:
     *   checkedAt = "2024-01-15 10:30:00" (thời điểm check-in)
     */
    @PrePersist
    protected void onCreate() {
        // Ghi nhận thời điểm check-in
        checkedAt = LocalDateTime.now();
    }
}
