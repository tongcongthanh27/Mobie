package com.eldercare.controller;

import com.eldercare.dto.ApiResponse;
import com.eldercare.dto.CheckInDto;
import com.eldercare.model.CheckIn;
import com.eldercare.model.enums.CheckInType;
import com.eldercare.service.CheckInService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * CheckInController - REST API cho quản lý điểm danh hằng ngày (Chức năng 7)
 * 
 * Mục đích:
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 *   - Theo dõi: Elderly có bình thường không? Có mở app không?
 *   - Phát hiện: Nếu elderly không check-in cả ngày → Gửi cảnh báo cho caregiver
 * 
 * Các endpoint chính:
 *   - POST /api/check-ins - Tạo check-in (ACTIVE hoặc PASSIVE)
 *   - GET /api/check-ins/elderly/{elderlyId} - Lấy lịch sử check-in
 * 
 * Check-in Types:
 *   - ACTIVE: Elderly chủ động bấm check-in (ví dụ: "Tôi khỏe")
 *   - PASSIVE: Hệ thống tự động ghi nhận (ví dụ: elderly vào app, có heart rate data, v.v.)
 * 
 * Scheduler:
 *   - DailyCheckinAlertScheduler: Chạy mỗi 10 phút, kiểm tra elderly có check-in hôm nay không
 *     → Nếu không → Gửi cảnh báo cho caregiver
 * 
 * Dependencies:
 *   - CheckInService: Business logic tạo & truy vấn check-in
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@RestController
@RequestMapping("/api/check-ins")
@RequiredArgsConstructor
public class CheckInController {

    // Service xử lý check-in logic
    private final CheckInService checkInService;

    /**
     * Tạo check-in (CHỨC NĂNG 7)
     * 
     * Elderly hoặc hệ thống ghi nhận: "Ngày hôm nay tôi đã check-in"
     * Dùng để theo dõi: Elderly có bình thường không? Có mở app không?
     * 
     * @param body - Request body chứa:
     *             {
     *               "elderlyId": 10,
     *               "type": "ACTIVE" (or "PASSIVE"),
     *               "notes": "Feeling good",  // optional
     *               "latitude": 10.7769,      // optional (vị trí khi check-in)
     *               "longitude": 106.7009
     *             }
     * 
     * @return ResponseEntity chứa CheckInDto:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": {
     *             "id": 1,
     *             "elderlyId": 10,
     *             "type": "ACTIVE",
     *             "notes": "Feeling good",
     *             "latitude": 10.7769,
     *             "longitude": 106.7009,
     *             "createdAt": "2024-01-15 14:30:45"
     *           }
     *         }
     * 
     * Side Effects:
     *   - Tạo record CheckIn trong DB
     *   - Ghi nhận: elderly check-in vào hôm nay
     *   - Nếu elderly không check-in cả ngày → DailyCheckinAlertScheduler sẽ gửi cảnh báo
     *   - Có thể lưu GPS location (nếu được cung cấp)
     * 
     * Check-in Types:
     *   - ACTIVE (chủ động): Elderly bấm "Check-in" trong app
     *                        → Caregiver biết elderly vẫn bình thường
     *   - PASSIVE (thụ động): Hệ thống ghi nhận tự động (ví dụ: khi elderly vào app, có activity)
     *                        → Dùng để track engagement
     * 
     * Flow:
     *   1. Parse request body: elderlyId, type, notes, lat, lng
     *   2. Gọi CheckInService.createCheckIn()
     *   3. Service tạo CheckIn record
     *   4. Trả về DTO
     * 
     * Database:
     *   INSERT INTO check_ins (elderly_id, type, notes, latitude, longitude, created_at)
     *   VALUES (?, ?, ?, ?, ?, NOW())
     * 
     * Ví dụ API calls:
     *   
     *   // ACTIVE check-in: Elderly tự bấm
     *   POST /api/check-ins
     *   {
     *     "elderlyId": 10,
     *     "type": "ACTIVE",
     *     "notes": "Tôi khỏe",
     *     "latitude": 10.7769,
     *     "longitude": 106.7009
     *   }
     *   
     *   // PASSIVE check-in: Hệ thống tự ghi nhận (khi elderly mở app)
     *   POST /api/check-ins
     *   {
     *     "elderlyId": 10,
     *     "type": "PASSIVE",
     *     "notes": "App opened"
     *   }
     * 
     * @see CheckInType - ACTIVE vs PASSIVE
     * @see CheckInService#createCheckIn - Business logic
     */
    @PostMapping
    public ResponseEntity<ApiResponse<CheckInDto>> create(@RequestBody Map<String, Object> body) {
        // Parse request body: Lấy elderly ID
        Long elderlyId = Long.valueOf(body.get("elderlyId").toString());
        // Parse request body: Lấy loại check-in (ACTIVE hoặc PASSIVE)
        String typeStr = (String) body.get("type");
        // Nếu type là "PASSIVE" → PASSIVE, ngược lại → ACTIVE (default)
        CheckInType type = typeStr != null && typeStr.equals("PASSIVE") ? CheckInType.PASSIVE : CheckInType.ACTIVE;
        // Parse request body: Lấy ghi chú (nếu có)
        String notes = (String) body.get("notes");
        // Parse request body: Lấy GPS latitude (nếu có)
        BigDecimal lat = body.get("latitude") != null ? new BigDecimal(body.get("latitude").toString()) : null;
        // Parse request body: Lấy GPS longitude (nếu có)
        BigDecimal lng = body.get("longitude") != null ? new BigDecimal(body.get("longitude").toString()) : null;

        // Gọi service để tạo check-in
        CheckIn checkIn = checkInService.createCheckIn(elderlyId, type, notes, lat, lng);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(CheckInDto.fromEntity(checkIn)));
    }

    /**
     * Lấy lịch sử check-in của một người cao tuổi (CHỨC NĂNG 7)
     * 
     * Caregiver có thể xem: Ngày nào elderly check-in, lúc mấy giờ, note gì
     * Dùng để phát hiện: Elderly có mở app hằng ngày không? Có bất thường không?
     * 
     * @param elderlyId - ID của người cao tuổi (required)
     * @param limit - Số lượng check-in tối đa (default: 30)
     *                Ví dụ: 30 → Lấy 30 lần check-in gần nhất (tới ~30 ngày)
     * 
     * @return ResponseEntity chứa danh sách CheckInDto:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": [
     *             {
     *               "id": 1,
     *               "type": "ACTIVE",
     *               "notes": "Feeling good",
     *               "createdAt": "2024-01-15 14:30:45"
     *             },
     *             {
     *               "id": 2,
     *               "type": "PASSIVE",
     *               "notes": "App opened",
     *               "createdAt": "2024-01-14 09:15:00"
     *             }
     *           ]
     *         }
     * 
     * Database Query:
     *   SELECT * FROM check_ins
     *   WHERE elderly_id = ?
     *   ORDER BY created_at DESC
     *   LIMIT 30
     * 
     * API Example:
     *   GET /api/check-ins/elderly/10?limit=30
     *   → Lấy 30 lần check-in gần nhất của elderly#10
     * 
     * Use Cases:
     *   - Caregiver muốn kiểm tra: Elderly có mở app hằng ngày không?
     *   - Phát hiện pattern: Những ngày nào elderly hay bỏ lỡ check-in?
     *   - Monitor engagement: Elderly có sử dụng app tích cực không?
     * 
     * @see CheckInService#getCheckInsByElderly - Query DB
     */
    @GetMapping("/elderly/{elderlyId}")
    public ResponseEntity<ApiResponse<List<CheckInDto>>> getByElderly(@PathVariable Long elderlyId,
                                                                      @RequestParam(defaultValue = "30") int limit) {
        // Query lịch sử check-in từ DB
        List<CheckIn> list = checkInService.getCheckInsByElderly(elderlyId, limit);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(list.stream().map(CheckInDto::fromEntity).toList()));
    }
}
