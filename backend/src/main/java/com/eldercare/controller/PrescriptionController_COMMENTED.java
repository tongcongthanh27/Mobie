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
 * PrescriptionController - REST API cho quản lý đơn thuốc (CRUD - Chức năng 1)
 * 
 * Mục đích:
 *   - Cung cấp các endpoint REST API để tạo, xem, sửa, xóa đơn thuốc
 *   - Quản lý danh sách thuốc trong mỗi đơn
 *   - Quản lý lịch uống thuốc (Chức năng 2)
 * 
 * Các endpoint chính:
 *   - GET /api/prescriptions/{id} - Lấy chi tiết 1 đơn thuốc theo ID
 *   - GET /api/prescriptions/elderly/{elderlyId} - Lấy tất cả đơn của một người cao tuổi
 *   - POST /api/prescriptions - Tạo đơn thuốc mới (Chức năng 1)
 *   - PUT /api/prescriptions/{id} - Cập nhật đơn thuốc (Chức năng 1)
 *   - DELETE /api/prescriptions/{id} - Xóa đơn thuốc (Chức năng 1)
 *   - POST /api/prescriptions/{id}/medications - Thêm thuốc vào đơn
 *   - PUT /api/prescriptions/medications/{medId} - Sửa thông tin thuốc
 *   - DELETE /api/prescriptions/medications/{medId} - Xóa thuốc
 * 
 * Dependencies:
 *   - PrescriptionService: Business logic, gọi repository để truy vấn DB
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@RestController
@RequestMapping("/api/prescriptions")
@RequiredArgsConstructor
public class PrescriptionController {

    private final PrescriptionService prescriptionService;

    /**
     * Lấy tất cả đơn thuốc của một người cao tuổi
     * 
     * @param elderlyId - ID của người cao tuổi (required)
     * @return ResponseEntity chứa danh sách các đơn thuốc (List<PrescriptionDto>)
     * 
     * API Response:
     *   - Status 200: Thành công
     *   - Body: {
     *       "success": true,
     *       "data": [
     *         {
     *           "id": 1,
     *           "title": "Huyết áp cao",
     *           "doctorName": "BS.Tâm",
     *           "startDate": "2024-01-01",
     *           "endDate": "2024-12-31",
     *           "medications": [...]
     *         }
     *       ]
     *     }
     * 
     * Ví dụ gọi API:
     *   GET /api/prescriptions/elderly/10
     * 
     * Side Effects:
     *   - Query database: SELECT * FROM prescriptions WHERE elderly_id = ?
     *   - Trả về DTO (không trả về entity trực tiếp để bảo mật)
     */
    @GetMapping("/elderly/{elderlyId}")
    public ResponseEntity<ApiResponse<List<PrescriptionDto>>> getByElderly(@PathVariable Long elderlyId) {
        List<Prescription> list = prescriptionService.findByElderlyId(elderlyId);
        return ResponseEntity.ok(ApiResponse.success(list.stream().map(PrescriptionDto::fromEntity).toList()));
    }

    /**
     * Lấy chi tiết 1 đơn thuốc theo ID
     * 
     * @param id - ID của đơn thuốc (required)
     * @return ResponseEntity chứa chi tiết đơn (PrescriptionDto)
     * 
     * API Response:
     *   - Status 200: Thành công
     *   - Body: {
     *       "success": true,
     *       "data": {
     *         "id": 1,
     *         "title": "Huyết áp cao",
     *         "medications": [
     *           {
     *             "id": 101,
     *             "name": "Aspirin",
     *             "dosage": "500mg",
     *             "schedules": [
     *               {"timeOfDay": "09:00", "dayOfWeek": "ALL"}
     *             ]
     *           }
     *         ]
     *       }
     *     }
     *   - Status 404: Không tìm thấy đơn
     * 
     * @throws RuntimeException nếu không tìm thấy đơn (elderlyId = id)
     */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<PrescriptionDto>> getById(@PathVariable Long id) {
        Prescription p = prescriptionService.findById(id);
        return ResponseEntity.ok(ApiResponse.success(PrescriptionDto.fromEntity(p)));
    }

    /**
     * Tạo đơn thuốc mới (CHỨC NĂNG 1: CRUD)
     * 
     * @param prescription - Đối tượng Prescription chứa thông tin đơn
     *                       Fields bắt buộc: title, elderly, startDate, endDate
     * @param createdBy - ID của người tạo (người giám hộ)
     * 
     * Request Body Example:
     *   {
     *     "title": "Huyết áp cao",
     *     "doctorName": "BS.Tâm",
     *     "notes": "Uống trước ăn",
     *     "startDate": "2024-01-01",
     *     "endDate": "2024-12-31",
     *     "elderly": {"id": 10}
     *   }
     * 
     * @return ResponseEntity với ID đơn mới tạo
     *         Status 200: Thành công
     * 
     * Side Effects:
     *   - INSERT vào bảng prescriptions
     *   - Ghi nhận người tạo (createdBy)
     *   - Set created_at = NOW()
     * 
     * @see PrescriptionService#create(Prescription, Long)
     */
    @PostMapping
    public ResponseEntity<ApiResponse<PrescriptionDto>> create(@RequestBody Prescription prescription,
                                                               @RequestParam Long createdBy) {
        // Gọi service để tạo đơn mới
        Prescription saved = prescriptionService.create(prescription, createdBy);
        // Chuyển từ entity → DTO để trả về client
        return ResponseEntity.ok(ApiResponse.success(PrescriptionDto.fromEntity(saved)));
    }

    /**
     * Cập nhật thông tin đơn thuốc (CHỨC NĂNG 1: CRUD)
     * 
     * @param id - ID của đơn cần cập nhật
     * @param body - Dữ liệu mới (title, notes, startDate, endDate, etc.)
     * 
     * Request Body Example:
     *   {
     *     "title": "Huyết áp cao - UPDATE",
     *     "notes": "Cập nhật theo BS"
     *   }
     * 
     * @return ResponseEntity với dữ liệu đơn sau cập nhật
     *         Status 200: Thành công
     *         Status 404: Không tìm thấy
     * 
     * Side Effects:
     *   - UPDATE bảng prescriptions
     *   - Set updated_at = NOW()
     *   - Không thay đổi createdBy, createdAt
     */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<PrescriptionDto>> update(@PathVariable Long id, @RequestBody Prescription body) {
        // Tìm đơn cũ để giữ lại các trường không thay đổi
        Prescription existing = prescriptionService.findById(id);
        // Gán ID, elderly từ bản ghi cũ
        body.setId(existing.getId());
        body.setElderly(existing.getElderly());
        // Gọi service để lưu
        Prescription saved = prescriptionService.update(body);
        return ResponseEntity.ok(ApiResponse.success(PrescriptionDto.fromEntity(saved)));
    }

    /**
     * Xóa đơn thuốc (CHỨC NĂNG 1: CRUD)
     * 
     * @param id - ID của đơn cần xóa
     * @return ResponseEntity với thông báo thành công
     *         Status 200: Thành công
     *         Status 404: Không tìm thấy
     * 
     * Side Effects:
     *   - DELETE từ bảng prescriptions (id)
     *   - Cascade delete tất cả medications của đơn này (ON DELETE CASCADE)
     *   - Cascade delete tất cả medication_schedules của những medications này
     *   - Cascade delete tất cả medication_history liên quan
     * 
     * Cảnh báo: Hành động này không thể hoàn tác!
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        prescriptionService.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa đơn thuốc thành công"));
    }

    // ==================== CHỨC NĂNG 2: THIẾT LẬP LỊCH UỐNG THUỐC ====================

    /**
     * Thêm lịch uống thuốc cho một loại thuốc (CHỨC NĂNG 2)
     * 
     * Ví dụ: Aspirin uống lúc 09:00 AM hàng ngày
     * 
     * @param medicationId - ID của thuốc
     * @param scheduleDto - DTO chứa thông tin lịch
     *                      Fields: timeOfDay (HH:MM), dayOfWeek (MON,TUE,...,ALL), reminderMinutesBefore (0-30)
     * 
     * Request Body Example:
     *   {
     *     "timeOfDay": "09:00",
     *     "dayOfWeek": "ALL",  // "ALL" hoặc "MON,WED,FRI"
     *     "reminderMinutesBefore": 15  // Nhắc nhở 15 phút trước
     *   }
     * 
     * @return MedicationScheduleDto - Lịch mới tạo
     * 
     * Side Effects:
     *   - INSERT vào bảng medication_schedules
     *   - MedicationReminderScheduler sẽ sử dụng để gửi reminder (Chức năng 4)
     */
    @PostMapping("/medications/{medicationId}/schedules")
    public ResponseEntity<ApiResponse<MedicationScheduleDto>> addSchedule(
            @PathVariable Long medicationId,
            @RequestBody MedicationScheduleDto scheduleDto) {
        // Gọi service để thêm lịch
        MedicationSchedule saved = prescriptionService.addSchedule(medicationId, scheduleDto);
        return ResponseEntity.ok(ApiResponse.success(MedicationScheduleDto.fromEntity(saved)));
    }

    /**
     * Cập nhật lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * @param scheduleId - ID của lịch cần cập nhật
     * @param scheduleDto - Dữ liệu mới
     * 
     * @return MedicationScheduleDto - Lịch sau cập nhật
     * 
     * Side Effects:
     *   - UPDATE bảng medication_schedules
     *   - Có thể kích hoạt/vô hiệu hóa lịch (isActive flag)
     */
    @PutMapping("/schedules/{scheduleId}")
    public ResponseEntity<ApiResponse<MedicationScheduleDto>> updateSchedule(
            @PathVariable Long scheduleId,
            @RequestBody MedicationScheduleDto scheduleDto) {
        MedicationSchedule updated = prescriptionService.updateSchedule(scheduleId, scheduleDto);
        return ResponseEntity.ok(ApiResponse.success(MedicationScheduleDto.fromEntity(updated)));
    }

    /**
     * Xóa lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * @param scheduleId - ID của lịch cần xóa
     * @return Thông báo thành công
     * 
     * Side Effects:
     *   - DELETE từ bảng medication_schedules
     *   - Những lần uống trong tương lai không còn reminder
     */
    @DeleteMapping("/schedules/{scheduleId}")
    public ResponseEntity<ApiResponse<Void>> deleteSchedule(@PathVariable Long scheduleId) {
        prescriptionService.deleteSchedule(scheduleId);
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa lịch uống thành công"));
    }
}
