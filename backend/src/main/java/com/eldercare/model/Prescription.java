package com.eldercare.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Prescription - Entity model cho đơn thuốc (CHỨC NĂNG 1, 2)
 * 
 * Mục đích:
 *   - Chức năng 1: Quản lý đơn thuốc (CRUD)
 *   - Chức năng 2: Thiết lập lịch uống thuốc
 * 
 * Database Table: prescriptions
 * 
 * Quan hệ:
 *   - Prescription → Elderly (N-to-1)
 *     * 1 elderly có nhiều prescriptions
 *     * Ví dụ: Nguyễn Văn A có 3 đơn thuốc
 *   
 *   - Prescription → Medication (1-to-many)
 *     * 1 prescription có nhiều medications
 *     * Ví dụ: Prescription#1 có 3 thuốc (Paracetamol, Aspirin, Ibuprofen)
 *   
 *   - Medication → MedicationSchedule (1-to-many)
 *     * Ví dụ: Paracetamol lúc 8h, 12h, 18h = 3 schedules
 * 
 * Cascade Delete:
 *   - Xóa Prescription → xóa tất cả Medications → xóa tất cả MedicationSchedules
 * 
 * Example JSON:
 *   {
 *     "id": 1,
 *     "elderly": { "id": 10, "fullName": "Nguyễn Văn A" },
 *     "title": "Đơn thuốc tháng 1",
 *     "doctorName": "Dr. Hoàng Văn B",
 *     "notes": "Uống thuốc huyết áp 2 lần/ngày",
 *     "startDate": "2024-01-01",
 *     "endDate": "2024-01-31",
 *     "createdBy": { "id": 5, "fullName": "BS Hoàng Văn B" },
 *     "medications": [
 *       {
 *         "id": 100,
 *         "name": "Paracetamol",
 *         "dosage": "500mg",
 *         "schedules": [...]
 *       }
 *     ],
 *     "createdAt": "2024-01-15 10:00:00",
 *     "updatedAt": "2024-01-15 10:00:00"
 *   }
 * 
 * @author ElderCare Team
 * @version 1.0
 */
@Entity
@Table(name = "prescriptions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Prescription {

    /**
     * Primary Key
     * 
     * @Id - Đánh dấu là primary key
     * @GeneratedValue - Auto-increment (1, 2, 3, ...)
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Người cao tuổi của đơn thuốc
     * 
     * Relationship: Many Prescriptions → One Elderly
     * - 1 elderly có nhiều prescriptions
     * - Foreign key: elderly_id
     * - NotNull: Mỗi prescription phải thuộc 1 elderly
     * 
     * Example:
     *   prescription.elderly.id = 10
     *   prescription.elderly.fullName = "Nguyễn Văn A"
     */
    @ManyToOne
    @JoinColumn(name = "elderly_id", nullable = false)
    private User elderly;

    /**
     * Tiêu đề của đơn thuốc
     * 
     * Ví dụ: "Đơn thuốc tháng 1", "Huyết áp cao", "Điều trị đau đầu", etc.
     * Required field
     */
    @Column(nullable = false)
    private String title;

    /**
     * Tên bác sĩ tạo đơn
     * 
     * Dùng để ghi nhận: Bác sĩ nào tạo đơn này?
     * Optional field (nullable)
     * 
     * Example: "Dr. Hoàng Văn B"
     */
    @Column(name = "doctor_name")
    private String doctorName;

    /**
     * Ghi chú từ bác sĩ
     * 
     * Hướng dẫn, cảnh báo, hoặc thông tin khác về đơn thuốc
     * Dùng columnDefinition = "TEXT" để cho phép text dài
     * Optional field
     * 
     * Example: "Uống thuốc huyết áp 2 lần/ngày, sau ăn 30 phút"
     */
    @Column(columnDefinition = "TEXT")
    private String notes;

    /**
     * Ngày bắt đầu đơn thuốc
     * 
     * Dùng để kiểm tra: Đơn này có hiệu lực hôm nay không?
     * Ví dụ: 2024-01-01 (từ ngày 1 tháng 1 2024)
     * Optional field (nullable)
     * 
     * MedicationReminderScheduler dùng này để filter:
     *   - if (today.isBefore(startDate)) → bỏ qua (prescription chưa bắt đầu)
     */
    @Column(name = "start_date")
    private LocalDate startDate;

    /**
     * Ngày kết thúc đơn thuốc
     * 
     * Đơn thuốc chỉ hiệu lực đến ngày này
     * Ví dụ: 2024-01-31 (hết hạn sau ngày 31 tháng 1 2024)
     * Optional field (nullable)
     * 
     * MedicationReminderScheduler dùng này để filter:
     *   - if (today.isAfter(endDate)) → bỏ qua (prescription đã hết hạn)
     */
    @Column(name = "end_date")
    private LocalDate endDate;

    /**
     * Người tạo đơn thuốc
     * 
     * Relationship: Many Prescriptions → One User (Doctor/Caregiver)
     * Foreign key: created_by
     * Optional field
     * 
     * Dùng để ghi nhận: Ai tạo đơn này? (Doctor? Caregiver?)
     * Example: createdBy.id = 5 (BS Hoàng Văn B)
     */
    @ManyToOne
    @JoinColumn(name = "created_by")
    private User createdBy;

    /**
     * Thời điểm tạo đơn thuốc
     * 
     * Auto-set bởi @PrePersist (khi save lần đầu)
     * Format: LocalDateTime (ví dụ: 2024-01-15 10:00:00)
     * 
     * Dùng để: Kiểm tra khi tạo đơn này?
     * Example: createdAt = LocalDateTime.now()
     */
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /**
     * Thời điểm cập nhật gần nhất
     * 
     * Auto-update bởi @PreUpdate (mỗi lần save)
     * Format: LocalDateTime
     * 
     * Dùng để: Biết lần cuối cập nhật đơn này khi nào?
     * Example: updatedAt = LocalDateTime.now()
     */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * Danh sách thuốc trong đơn
     * 
     * Relationship: One Prescription → Many Medications (1-to-many)
     * Inverse side: mappedBy = "prescription" (Medication.prescription)
     * Cascade: CascadeType.ALL (xóa Prescription → xóa tất cả Medications)
     * OrphanRemoval: true (nếu remove medication khỏi list → xóa medication)
     * 
     * @JsonIgnoreProperties: Tránh circular reference (prescription.medications[0].prescription)
     * @Builder.Default: Builder sẽ init list = new ArrayList<>()
     * 
     * Example:
     *   prescription.medications.add(medication1); // Paracetamol
     *   prescription.medications.add(medication2); // Aspirin
     *   prescription.medications.add(medication3); // Ibuprofen
     */
    @OneToMany(mappedBy = "prescription", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnoreProperties({"prescription"})
    @Builder.Default
    private List<Medication> medications = new ArrayList<>();

    /**
     * @PrePersist - Lifecycle callback: Chạy TRƯỚC lần save đầu tiên
     * 
     * Dùng để auto-set:
     *   - createdAt = LocalDateTime.now()
     *   - updatedAt = LocalDateTime.now()
     * 
     * Khi save Prescription lần đầu:
     *   1. Constructor gọi
     *   2. @PrePersist gọi → set createdAt, updatedAt
     *   3. DB save
     */
    @PrePersist
    protected void onCreate() {
        // Ghi nhận thời điểm tạo
        createdAt = LocalDateTime.now();
        // Ghi nhận thời điểm cập nhật (ban đầu = thời điểm tạo)
        updatedAt = LocalDateTime.now();
    }

    /**
     * @PreUpdate - Lifecycle callback: Chạy TRƯỚC update (merge)
     * 
     * Dùng để auto-update:
     *   - updatedAt = LocalDateTime.now()
     * 
     * Khi update Prescription (ví dụ: cập nhật notes):
     *   1. Entity load từ DB
     *   2. Thay đổi field (notes = "New notes")
     *   3. @PreUpdate gọi → set updatedAt = NOW()
     *   4. DB update
     */
    @PreUpdate
    protected void onUpdate() {
        // Cập nhật thời điểm update
        updatedAt = LocalDateTime.now();
    }
}
