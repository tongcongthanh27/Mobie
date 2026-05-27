package com.eldercare.controller;

import com.eldercare.dto.ApiResponse;
import com.eldercare.dto.MedicationDto;
import com.eldercare.dto.MedicationScheduleDto;
import com.eldercare.dto.PrescriptionDto;
import com.eldercare.model.Medication;
import com.eldercare.model.MedicationSchedule;
import com.eldercare.model.Prescription;
import com.eldercare.service.PrescriptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/**
 * PrescriptionController - REST API cho quản lý đơn thuốc (CRUD - Chức năng 1, 2)
 * 
 * Mục đích:
 *   1. Chức năng 1: CRUD đơn thuốc - Tạo, xem, sửa, xóa đơn thuốc
 *   2. Chức năng 2: Thiết lập lịch uống thuốc - Quản lý thời gian uống từng loại thuốc
 * 
 * Các endpoint chính:
 *   - GET /api/prescriptions/elderly/{elderlyId} - Lấy tất cả đơn của một người cao tuổi
 *   - GET /api/prescriptions/{id} - Lấy chi tiết 1 đơn thuốc
 *   - POST /api/prescriptions - Tạo đơn thuốc mới
 *   - PUT /api/prescriptions/{id} - Cập nhật đơn thuốc
 *   - DELETE /api/prescriptions/{id} - Xóa đơn thuốc
 *   - POST /api/prescriptions/{prescriptionId}/medications - Thêm thuốc vào đơn
 *   - POST /api/prescriptions/medications/{medicationId}/schedules - Thiết lập lịch uống
 *   - PUT /api/prescriptions/medications/{medicationId} - Cập nhật thông tin thuốc
 *   - DELETE /api/prescriptions/medications/{medicationId} - Xóa thuốc khỏi đơn
 *   - PUT /api/prescriptions/schedules/{scheduleId} - Cập nhật lịch uống
 *   - DELETE /api/prescriptions/schedules/{scheduleId} - Xóa lịch uống
 * 
 * Dependencies:
 *   - PrescriptionService: Xử lý business logic, gọi repository để truy vấn DB
 *   - Database: prescriptions, medications, medication_schedules tables
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@RestController
@RequestMapping("/api/prescriptions")
@RequiredArgsConstructor
public class PrescriptionController {

    // Service xử lý CRUD đơn thuốc & lịch uống
    private final PrescriptionService prescriptionService;

    /**
     * Lấy tất cả đơn thuốc của một người cao tuổi (CHỨC NĂNG 1: READ)
     * 
     * Người giám hộ có thể xem danh sách tất cả đơn thuốc của người cao tuổi
     * 
     * @param elderlyId - ID của người cao tuổi (required)
     * @return ResponseEntity chứa danh sách đơn thuốc dưới dạng DTO
     *         Status 200: Thành công
     *         Status 404: Người cao tuổi không tồn tại
     * 
     * API: GET /api/prescriptions/elderly/10
     * Response: {
     *   "success": true,
     *   "data": [
     *     {
     *       "id": 1,
     *       "title": "Huyết áp cao",
     *       "doctorName": "BS.Tâm",
     *       "startDate": "2024-01-01",
     *       "endDate": "2024-12-31",
     *       "medications": [...]
     *     }
     *   ]
     * }
     * 
     * Database: SELECT * FROM prescriptions WHERE elderly_id = ? ORDER BY created_at DESC
     */
    @GetMapping("/elderly/{elderlyId}")
    public ResponseEntity<ApiResponse<List<PrescriptionDto>>> getByElderly(@PathVariable Long elderlyId) {
        // Gọi service để lấy danh sách đơn
        List<Prescription> list = prescriptionService.findByElderlyId(elderlyId);
        // Chuyển đổi từ entity sang DTO (để không trả về sensitive data)
        return ResponseEntity.ok(ApiResponse.success(list.stream().map(PrescriptionDto::fromEntity).toList()));
    }

    /**
     * Lấy chi tiết 1 đơn thuốc theo ID (CHỨC NĂNG 1: READ)
     * 
     * Lấy thông tin đầy đủ của 1 đơn: tên, bác sĩ, ghi chú, danh sách thuốc, lịch uống
     * 
     * @param id - ID của đơn thuốc (required)
     * @return ResponseEntity chứa chi tiết đơn thuốc
     *         Status 200: Thành công
     *         Status 404: Đơn thuốc không tồn tại
     * 
     * API: GET /api/prescriptions/1
     * Response: {
     *   "success": true,
     *   "data": {
     *     "id": 1,
     *     "title": "Huyết áp cao",
     *     "medications": [
     *       {
     *         "id": 101,
     *         "name": "Aspirin",
     *         "dosage": "500mg",
     *         "schedules": [{...}]
     *       }
     *     ]
     *   }
     * }
     */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<PrescriptionDto>> getById(@PathVariable Long id) {
        // Tìm đơn từ DB
        Prescription p = prescriptionService.findById(id);
        // Chuyển sang DTO
        return ResponseEntity.ok(ApiResponse.success(PrescriptionDto.fromEntity(p)));
    }

    /**
     * Tạo đơn thuốc mới (CHỨC NĂNG 1: CREATE)
     * 
     * Người giám hộ tạo đơn thuốc mới cho người cao tuổi
     * 
     * @param prescription - Đối tượng chứa thông tin đơn
     *                       Fields: title (tên), doctorName, notes, startDate, endDate, elderly
     * @param createdBy - ID của người tạo (người giám hộ) - required
     * 
     * Request body: {
     *   "title": "Huyết áp cao",
     *   "doctorName": "BS.Tâm",
     *   "notes": "Uống trước ăn",
     *   "startDate": "2024-01-01",
     *   "endDate": "2024-12-31",
     *   "elderly": {"id": 10}
     * }
     * 
     * @return ResponseEntity với thông tin đơn mới tạo (gồm ID tự động)
     * 
     * Side effects:
     *   - INSERT vào bảng prescriptions
     *   - Ghi nhận người tạo (createdBy)
     *   - Set created_at = hiện tại
     * 
     * Database: INSERT INTO prescriptions (elderly_id, title, doctor_name, notes, start_date, end_date, created_by, created_at)
     *          VALUES (?, ?, ?, ?, ?, ?, ?, NOW())
     */
    @PostMapping
    public ResponseEntity<ApiResponse<PrescriptionDto>> create(@RequestBody Prescription prescription,
                                                               @RequestParam Long createdBy) {
        // Gọi service để tạo đơn mới
        Prescription saved = prescriptionService.create(prescription, createdBy);
        // Trả về DTO
        return ResponseEntity.ok(ApiResponse.success(PrescriptionDto.fromEntity(saved)));
    }

    /**
     * Cập nhật thông tin đơn thuốc (CHỨC NĂNG 1: UPDATE)
     * 
     * Cập nhật các thông tin như tên đơn, ghi chú, ngày kết thúc, v.v.
     * 
     * @param id - ID của đơn cần cập nhật
     * @param body - Dữ liệu mới (title, doctorName, notes, startDate, endDate)
     * 
     * Request body: {
     *   "title": "Huyết áp cao - CẬP NHẬT",
     *   "notes": "Cập nhật theo BS"
     * }
     * 
     * @return ResponseEntity với dữ liệu đơn sau cập nhật
     * 
     * Side effects:
     *   - UPDATE bảng prescriptions
     *   - Ghi nhận updated_at = hiện tại
     *   - Không thay đổi createdBy, createdAt
     * 
     * Database: UPDATE prescriptions SET title=?, notes=?, start_date=?, end_date=?, updated_at=NOW()
     *          WHERE id=?
     */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<PrescriptionDto>> update(@PathVariable Long id, @RequestBody Prescription body) {
        // Lấy đơn cũ để bảo tồn các field không được sửa
        Prescription existing = prescriptionService.findById(id);
        // Giữ lại ID và elderly (không cho phép thay đổi)
        body.setId(existing.getId());
        body.setElderly(existing.getElderly());
        // Gọi service để cập nhật
        Prescription saved = prescriptionService.update(body);
        // Trả về DTO
        return ResponseEntity.ok(ApiResponse.success(PrescriptionDto.fromEntity(saved)));
    }

    /**
     * Xóa đơn thuốc (CHỨC NĂNG 1: DELETE)
     * 
     * Xóa toàn bộ đơn thuốc và tất cả dữ liệu liên quan (thuốc, lịch uống, lịch sử uống)
     * 
     * @param id - ID của đơn cần xóa
     * @return ResponseEntity với thông báo xóa thành công
     * 
     * Side effects:
     *   - DELETE từ bảng prescriptions
     *   - Cascade delete tất cả medications của đơn này
     *   - Cascade delete tất cả medication_schedules
     *   - Cascade delete tất cả medication_history
     * 
     * Database: DELETE FROM prescriptions WHERE id = ?
     *          (Trigger cascade delete trên các bảng con)
     * 
     * Cảnh báo: Hành động này KHÔNG thể hoàn tác! Tất cả dữ liệu liên quan bị xóa.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<String>> delete(@PathVariable Long id) {
        // Gọi service để xóa
        prescriptionService.delete(id);
        // Trả về thông báo thành công
        return ResponseEntity.ok(ApiResponse.success("Đã xóa", "OK"));
    }

    /**
     * Thêm thuốc mới vào đơn (CHỨC NĂNG 1 mở rộng)
     * 
     * Khi tạo đơn, người giám hộ thêm từng loại thuốc vào đơn
     * Ví dụ: Aspirin 500mg, Ibuprofen 1000mg, v.v.
     * 
     * @param prescriptionId - ID của đơn cần thêm thuốc
     * @param medication - Thông tin thuốc (name, dosage, unit, quantity, instructions)
     * 
     * Request body: {
     *   "name": "Aspirin",
     *   "dosage": "500mg",
     *   "unit": "viên",
     *   "quantity": 30,
     *   "instructions": "Uống trước ăn"
     * }
     * 
     * @return ResponseEntity với thông tin thuốc vừa thêm
     * 
     * Side effects:
     *   - INSERT vào bảng medications
     *   - Liên kết với prescription
     *   - Có thể gọi PrescriptionService.addSchedule() tiếp theo để thiết lập lịch
     * 
     * Database: INSERT INTO medications (prescription_id, name, dosage, unit, quantity, instructions)
     *          VALUES (?, ?, ?, ?, ?, ?)
     */
    @PostMapping("/{prescriptionId}/medications")
    public ResponseEntity<ApiResponse<MedicationDto>> addMedication(@PathVariable Long prescriptionId,
                                                                    @RequestBody Medication medication) {
        // Gọi service để thêm thuốc
        Medication saved = prescriptionService.addMedication(prescriptionId, medication);
        // Trả về DTO
        return ResponseEntity.ok(ApiResponse.success(MedicationDto.fromEntity(saved)));
    }

    /**
     * Thiết lập lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * Sau khi thêm thuốc, cần thiết lập: Lúc mấy giờ mỗi ngày, nhắc nhở bao lâu trước
     * Ví dụ: Aspirin uống lúc 09:00 AM hàng ngày, nhắc 15 phút trước
     * 
     * @param medicationId - ID của thuốc cần thiết lập lịch
     * @param body - Thông tin lịch: {
     *                "timeOfDay": "09:00",          (Giờ uống - HH:MM format)
     *                "reminderMinutesBefore": 15    (Nhắc trước bao nhiêu phút, default: 15)
     *              }
     * 
     * @return ResponseEntity với thông tin lịch vừa tạo
     * 
     * Side effects:
     *   - INSERT vào bảng medication_schedules
     *   - MedicationReminderScheduler sẽ sử dụng để gửi reminder push notification
     *   - Ghi nhận: Lúc (timeOfDay - reminderMinutesBefore) sẽ gửi reminder
     * 
     * Database: INSERT INTO medication_schedules (medication_id, time_of_day, day_of_week, reminder_minutes_before, is_active, created_at)
     *          VALUES (?, ?, 'ALL', ?, true, NOW())
     * 
     * Ví dụ:
     *   POST /api/prescriptions/medications/101/schedules
     *   Body: {
     *     "timeOfDay": "09:00",
     *     "reminderMinutesBefore": 15
     *   }
     *   → Sẽ lên lịch: 09:00 AM hàng ngày, nhắc 08:45 AM
     */
    @PostMapping("/medications/{medicationId}/schedules")
    public ResponseEntity<ApiResponse<MedicationScheduleDto>> addSchedule(@PathVariable Long medicationId,
                                                                          @RequestBody Map<String, Object> body) {
        // Parse request: Lấy giờ uống từ body (ví dụ: "08:00")
        String timeStr = (String) body.get("timeOfDay");
        // Lấy số phút nhắc nhở (mặc định 15 nếu không có)
        Integer reminder = body.get("reminderMinutesBefore") != null
                ? (Integer) body.get("reminderMinutesBefore") : 15;
        // Chuyển đổi string thành LocalTime object
        LocalTime time = LocalTime.parse(timeStr != null ? timeStr : "08:00");
        // Gọi service để tạo lịch
        MedicationSchedule schedule = prescriptionService.addSchedule(medicationId, time, reminder);
        // Trả về DTO
        return ResponseEntity.ok(ApiResponse.success(MedicationScheduleDto.fromEntity(schedule)));
    }

    /**
     * Cập nhật thông tin thuốc (CHỨC NĂNG 1 mở rộng)
     * 
     * Cập nhật tên, liều lượng, số lượng của thuốc
     * 
     * @param medicationId - ID của thuốc cần cập nhật
     * @param body - Dữ liệu mới (name, dosage, unit, quantity, instructions)
     * 
     * Request body: {
     *   "name": "Aspirin NEW",
     *   "dosage": "1000mg"
     * }
     * 
     * @return ResponseEntity với thông tin thuốc sau cập nhật
     * 
     * Database: UPDATE medications SET name=?, dosage=?, unit=?, quantity=? WHERE id=?
     */
    @PutMapping("/medications/{medicationId}")
    public ResponseEntity<ApiResponse<MedicationDto>> updateMedication(
            @PathVariable Long medicationId,
            @RequestBody Medication body
    ) {
        // Gọi service để cập nhật
        Medication saved = prescriptionService.updateMedication(medicationId, body);
        // Trả về DTO
        return ResponseEntity.ok(ApiResponse.success(MedicationDto.fromEntity(saved)));
    }

    /**
     * Xóa thuốc khỏi đơn (CHỨC NĂNG 1 mở rộng)
     * 
     * Xóa thuốc đã thêm trong đơn
     * 
     * @param medicationId - ID của thuốc cần xóa
     * @return ResponseEntity với thông báo xóa thành công
     * 
     * Side effects:
     *   - DELETE từ bảng medications
     *   - Cascade delete tất cả medication_schedules của thuốc này
     *   - Cascade delete tất cả medication_history
     * 
     * Database: DELETE FROM medications WHERE id=?
     */
    @DeleteMapping("/medications/{medicationId}")
    public ResponseEntity<ApiResponse<String>> deleteMedication(@PathVariable Long medicationId) {
        // Gọi service để xóa
        prescriptionService.deleteMedication(medicationId);
        // Trả về thông báo
        return ResponseEntity.ok(ApiResponse.success("Đã xóa", "OK"));
    }

    /**
     * Cập nhật lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * Thay đổi giờ uống, thời gian nhắc nhở, hoặc bật/tắt lịch
     * 
     * @param scheduleId - ID của lịch cần cập nhật
     * @param body - Dữ liệu mới: {
     *                "timeOfDay": "14:00",          (Giờ mới)
     *                "reminderMinutesBefore": 30,   (Thời gian nhắc mới)
     *                "isActive": true               (Bật/tắt lịch)
     *              }
     * 
     * @return ResponseEntity với thông tin lịch sau cập nhật
     * 
     * Side effects:
     *   - UPDATE bảng medication_schedules
     *   - Nếu isActive=false: Scheduler sẽ không gửi reminder
     *   - Nếu isActive=true: Scheduler sẽ hoạt động lại
     * 
     * Ví dụ cập nhật:
     *   - Thay đổi từ 09:00 → 14:00
     *   - Tăng thời gian nhắc từ 15 → 30 phút
     *   - Tắt lịch (isActive = false)
     */
    @PutMapping("/schedules/{scheduleId}")
    public ResponseEntity<ApiResponse<MedicationScheduleDto>> updateSchedule(
            @PathVariable Long scheduleId,
            @RequestBody Map<String, Object> body
    ) {
        // Parse request: Lấy các field từ body
        String timeStr = body.get("timeOfDay") != null ? body.get("timeOfDay").toString() : null;
        Integer reminder = body.get("reminderMinutesBefore") != null
                ? Integer.valueOf(body.get("reminderMinutesBefore").toString()) : null;
        Boolean isActive = body.get("isActive") != null ? Boolean.valueOf(body.get("isActive").toString()) : null;
        // Chuyển đổi timeStr thành LocalTime
        LocalTime time = timeStr != null ? LocalTime.parse(timeStr) : null;
        // Gọi service để cập nhật
        MedicationSchedule saved = prescriptionService.updateSchedule(scheduleId, time, reminder, isActive);
        // Trả về DTO
        return ResponseEntity.ok(ApiResponse.success(MedicationScheduleDto.fromEntity(saved)));
    }

    /**
     * Xóa lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * Xóa lịch uống, những lần nhắc trong tương lai sẽ không được gửi
     * Nhưng lịch sử uống cũ vẫn được giữ lại
     * 
     * @param scheduleId - ID của lịch cần xóa
     * @return ResponseEntity với thông báo xóa thành công
     * 
     * Side effects:
     *   - DELETE từ bảng medication_schedules
     *   - Dừng gửi reminder push notification cho lịch này
     *   - Lịch sử uống (medication_history) vẫn được giữ
     * 
     * Database: DELETE FROM medication_schedules WHERE id=?
     */
    @DeleteMapping("/schedules/{scheduleId}")
    public ResponseEntity<ApiResponse<String>> deleteSchedule(@PathVariable Long scheduleId) {
        // Gọi service để xóa
        prescriptionService.deleteSchedule(scheduleId);
        // Trả về thông báo
        return ResponseEntity.ok(ApiResponse.success("Đã xóa", "OK"));
    }
}
