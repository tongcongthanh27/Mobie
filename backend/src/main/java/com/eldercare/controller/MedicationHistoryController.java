package com.eldercare.controller;

import com.eldercare.dto.ApiResponse;
import com.eldercare.dto.MedicationHistoryDto;
import com.eldercare.model.MedicationHistory;
import com.eldercare.service.MedicationHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * MedicationHistoryController - REST API cho xác nhận & ghi nhận uống thuốc (Chức năng 3, 4)
 * 
 * Mục đích:
 *   - Chức năng 3: Xác nhận đã uống thuốc - Ghi nhận khi elderly uống thuốc
 *   - Chức năng 4: Ghi nhận lịch sử uống thuốc - Truy vấn lịch sử uống
 * 
 * Các endpoint chính:
 *   - POST /api/medication-history/confirm - Xác nhận đã uống (Chức năng 3)
 *   - POST /api/medication-history/skip - Bỏ qua lần uống (Chức năng 3)
 *   - GET /api/medication-history/elderly/{elderlyId} - Lấy lịch sử uống (Chức năng 4)
 * 
 * Dependencies:
 *   - MedicationHistoryService: Business logic xác nhận & truy vấn lịch sử
 *   - Database: medication_history, medication_schedules tables
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@RestController
@RequestMapping("/api/medication-history")
@RequiredArgsConstructor
public class MedicationHistoryController {

    // Service xử lý xác nhận uống & lịch sử
    private final MedicationHistoryService historyService;

    /**
     * Xác nhận đã uống thuốc (CHỨC NĂNG 3)
     * 
     * Khi elderly xác nhận "Tôi đã uống thuốc" trong app, gọi API này
     * Hệ thống sẽ:
     *   1. Tạo/cập nhật MedicationHistory record
     *   2. Ghi nhận: status = TAKEN, takenAt = hiện tại
     *   3. Gửi WebSocket message real-time cho elderly & caregiver
     * 
     * @param body - Request body chứa:
     *             {
     *               "scheduleId": 101,
     *               "scheduledTime": "2024-01-15T09:00:00"
     *             }
     *             - scheduleId: ID của MedicationSchedule (lịch uống)
     *             - scheduledTime: Giờ lên lịch uống (ISO 8601 format)
     * 
     * @return ResponseEntity chứa MedicationHistoryDto:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": {
     *             "id": 1001,
     *             "scheduleId": 101,
     *             "medicationName": "Aspirin",
     *             "scheduledTime": "2024-01-15T09:00:00",
     *             "takenAt": "2024-01-15T09:05:30",
     *             "status": "TAKEN",
     *             "notes": null
     *           }
     *         }
     * 
     * Side Effects:
     *   - INSERT hoặc UPDATE medication_history
     *   - status = TAKEN, takenAt = NOW()
     *   - Gửi WebSocket broadcast /topic/med-history/{elderlyId}
     *   - Caregiver & elderly app được cập nhật real-time
     * 
     * Database:
     *   - SELECT * FROM medication_history 
     *     WHERE medication_schedule_id = ? AND scheduled_time = ?
     *   - UPDATE medication_history SET taken_at = NOW(), status = 'TAKEN'
     *     OR
     *   - INSERT INTO medication_history (schedule_id, scheduled_time, taken_at, status, created_at)
     *     VALUES (?, ?, NOW(), 'TAKEN', NOW())
     * 
     * Ví dụ API call:
     *   POST /api/medication-history/confirm
     *   Body: {
     *     "scheduleId": 101,
     *     "scheduledTime": "2024-01-15T09:00:00"
     *   }
     * 
     * @see MedicationHistoryService#confirmTaken - Business logic
     */
    @PostMapping("/confirm")
    public ResponseEntity<ApiResponse<MedicationHistoryDto>> confirmTaken(@RequestBody Map<String, Object> body) {
        // Parse request: Lấy schedule ID
        Long scheduleId = Long.valueOf(body.get("scheduleId").toString());
        // Parse request: Lấy thời điểm lên lịch
        String timeStr = body.get("scheduledTime").toString();
        // Chuyển đổi string thành LocalDateTime
        LocalDateTime scheduledTime = LocalDateTime.parse(timeStr);
        // Gọi service để xác nhận uống
        MedicationHistory history = historyService.confirmTaken(scheduleId, scheduledTime);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(MedicationHistoryDto.fromEntity(history)));
    }

    /**
     * Bỏ qua lần uống thuốc (CHỨC NĂNG 3 mở rộng)
     * 
     * Khi elderly muốn bỏ qua lần uống (lý do: quên, bệnh, phản ứng, v.v.)
     * Hệ thống sẽ ghi nhận: status = SKIPPED
     * 
     * @param body - Request body chứa:
     *             {
     *               "scheduleId": 101,
     *               "scheduledTime": "2024-01-15T09:00:00",
     *               "notes": "Bệnh dạ dày, không uống được"  // optional
     *             }
     * 
     * @return ResponseEntity chứa MedicationHistoryDto:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": {
     *             "id": 1001,
     *             "status": "SKIPPED",
     *             "takenAt": "2024-01-15T09:15:00",
     *             "notes": "Bệnh dạ dày, không uống được"
     *           }
     *         }
     * 
     * Side Effects:
     *   - INSERT hoặc UPDATE medication_history
     *   - status = SKIPPED, takenAt = NOW()
     *   - Lưu ghi chú (notes) từ elderly
     *   - Gửi WebSocket broadcast real-time
     *   - Caregiver có thể xem: "lần nào elderly bỏ qua"
     * 
     * Database:
     *   UPDATE medication_history SET status = 'SKIPPED', taken_at = NOW(), notes = ?
     *   WHERE schedule_id = ? AND scheduled_time = ?
     * 
     * Ví dụ API call:
     *   POST /api/medication-history/skip
     *   Body: {
     *     "scheduleId": 101,
     *     "scheduledTime": "2024-01-15T09:00:00",
     *     "notes": "Bệnh dạ dày, không uống được"
     *   }
     * 
     * @see MedicationHistoryService#skip - Business logic
     */
    @PostMapping("/skip")
    public ResponseEntity<ApiResponse<MedicationHistoryDto>> skip(@RequestBody Map<String, Object> body) {
        // Parse request: Lấy schedule ID
        Long scheduleId = Long.valueOf(body.get("scheduleId").toString());
        // Parse request: Lấy thời điểm lên lịch
        String timeStr = body.get("scheduledTime").toString();
        // Chuyển đổi string thành LocalDateTime
        LocalDateTime scheduledTime = LocalDateTime.parse(timeStr);
        // Parse request: Lấy ghi chú (nếu có)
        String notes = body.get("notes") != null ? body.get("notes").toString() : null;
        // Gọi service để ghi nhận bỏ qua
        MedicationHistory history = historyService.skip(scheduleId, scheduledTime, notes);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(MedicationHistoryDto.fromEntity(history)));
    }

    /**
     * Lấy lịch sử uống thuốc của một người cao tuổi (CHỨC NĂNG 4)
     * 
     * Caregiver có thể xem lịch sử: Ngày nào, ai uống gì, có uống hay không, bỏ qua bao nhiêu lần
     * Hỗ trợ filter theo thời gian (startDate - endDate)
     * 
     * @param elderlyId - ID của người cao tuổi (required)
     * @param start - Thời điểm bắt đầu (ISO 8601 format, ví dụ: "2024-01-01T00:00:00")
     * @param end - Thời điểm kết thúc (ISO 8601 format, ví dụ: "2024-01-31T23:59:59")
     * 
     * @return ResponseEntity chứa danh sách MedicationHistoryDto:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": [
     *             {
     *               "id": 1001,
     *               "medicationName": "Aspirin",
     *               "scheduledTime": "2024-01-15T09:00:00",
     *               "takenAt": "2024-01-15T09:05:30",
     *               "status": "TAKEN"
     *             },
     *             {
     *               "id": 1002,
     *               "medicationName": "Ibuprofen",
     *               "scheduledTime": "2024-01-15T14:00:00",
     *               "takenAt": null,
     *               "status": "MISSED"
     *             },
     *             {
     *               "id": 1003,
     *               "medicationName": "Amoxicillin",
     *               "scheduledTime": "2024-01-15T20:00:00",
     *               "takenAt": "2024-01-15T19:55:00",
     *               "status": "SKIPPED",
     *               "notes": "Bệnh dạ dày"
     *             }
     *           ]
     *         }
     * 
     * Database Query:
     *   SELECT * FROM medication_history
     *   WHERE elderly_id = ?
     *     AND scheduled_time BETWEEN ? AND ?
     *   ORDER BY scheduled_time DESC
     * 
     * Status có thể:
     *   - TAKEN: Đã uống (taken_at ≠ null)
     *   - MISSED: Quên uống (scheduled_time đã qua, nhưng không bấm confirm hay skip)
     *   - SKIPPED: Bỏ qua (status = SKIPPED)
     *   - PENDING: Chưa đến giờ / chưa xác nhận (hiếm khi trả về)
     * 
     * Ví dụ API call:
     *   GET /api/medication-history/elderly/10?start=2024-01-01T00:00:00&end=2024-01-31T23:59:59
     *   → Lấy lịch sử uống thuốc của elderly#10 trong tháng 1
     * 
     * Use Cases:
     *   - Caregiver muốn kiểm tra: Elderly có tuân thủ lịch uống không?
     *   - Dùng để báo cáo compliance (tuân thủ) cho bác sĩ
     *   - Phát hiện pattern: Những ngày nào elderly hay quên uống?
     * 
     * @see MedicationHistoryService#getHistoryByElderly - Query DB
     */
    @GetMapping("/elderly/{elderlyId}")
    public ResponseEntity<ApiResponse<List<MedicationHistoryDto>>> getByElderly(
            @PathVariable Long elderlyId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end) {
        // Query lịch sử uống từ DB (trong khoảng start - end)
        List<MedicationHistory> list = historyService.getHistoryByElderly(elderlyId, start, end);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(list.stream().map(MedicationHistoryDto::fromEntity).toList()));
    }
}
