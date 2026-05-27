package com.eldercare.controller;

import com.eldercare.dto.ApiResponse;
import com.eldercare.dto.AlertDto;
import com.eldercare.model.Alert;
import com.eldercare.service.AlertService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * AlertController - REST API cho cảnh báo & SOS (Chức năng 5, 6, 7)
 * 
 * Mục đích:
 *   - Chức năng 5: Gửi cảnh báo khẩn cấp đến người giám hộ (SOS alerts)
 *   - Chức năng 6: Gửi vị trí GPS khi SOS (Location tracking)
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày (Check-in alerts)
 * 
 * Các endpoint chính:
 *   - POST /api/alerts/sos - Kích hoạt nút SOS khẩn cấp (Chức năng 5, 6)
 *   - GET /api/alerts/caregiver/{caregiverId} - Lấy danh sách cảnh báo (Chức năng 5)
 *   - GET /api/alerts/caregiver/{caregiverId}/unread-count - Đếm cảnh báo chưa đọc
 *   - PUT /api/alerts/{id}/read - Đánh dấu cảnh báo đã đọc
 * 
 * Alert Types:
 *   - SOS: Nút khẩn cấp (Chức năng 5, 6)
 *   - CHECK_IN_MISSING: Không điểm danh (Chức năng 7)
 *   - MEDICATION_MISSING: Bỏ lỡ uống thuốc (Chức năng 4)
 * 
 * Features:
 *   - Real-time push notifications (via Firebase/Expo)
 *   - WebSocket real-time updates (STOMP)
 *   - GPS location tracking (latitude, longitude)
 * 
 * Dependencies:
 *   - AlertService: Business logic để tạo & quản lý alerts
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@RestController
@RequestMapping("/api/alerts")
@RequiredArgsConstructor
public class AlertController {

    // Service xử lý alert logic
    private final AlertService alertService;

    /**
     * Kích hoạt nút SOS khẩn cấp (CHỨC NĂNG 5 & 6)
     * 
     * Khi người cao tuổi bấm nút SOS, hệ thống sẽ:
     *   1. Tạo cảnh báo loại SOS
     *   2. Gửi push notification tới TẤT CẢ người giám hộ
     *   3. Gửi vị trí GPS hiện tại
     *   4. Gửi WebSocket message real-time
     * 
     * @param body - Request body chứa:
     *             {
     *               "elderlyId": 10,
     *               "latitude": 10.7769,
     *               "longitude": 106.7009
     *             }
     * 
     * @return ResponseEntity chứa Alert mới tạo:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": {
     *             "id": 1,
     *             "title": "🆘 SOS Khẩn cấp",
     *             "message": "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!",
     *             "alertType": "SOS",
     *             "latitude": 10.7769,
     *             "longitude": 106.7009,
     *             "isRead": false,
     *             "createdAt": "2024-01-15 14:30:45"
     *           }
     *         }
     * 
     * Side Effects:
     *   - Tạo Alert record trong DB (1 record cho mỗi caregiver)
     *   - Gửi push notification cho tất cả caregiver (Firebase Cloud Messaging)
     *   - Gửi WebSocket message /topic/alerts/{caregiverId} (real-time)
     *   - Lưu GPS coordinates (nếu được cung cấp)
     * 
     * Push Notification Data:
     *   {
     *     "type": "SOS",
     *     "elderlyName": "Nguyễn Văn A",
     *     "elderlyId": 10,
     *     "lat": 10.7769,
     *     "lng": 106.7009,
     *     "title": "🆘 SOS Khẩn cấp",
     *     "message": "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!"
     *   }
     * 
     * Database:
     *   INSERT INTO alerts (elderly_id, caregiver_id, alert_type, title, message, latitude, longitude, is_read, created_at)
     *   VALUES (?, ?, 'SOS', '🆘 SOS Khẩn cấp', '...', ?, ?, false, NOW())
     *   -- Lặp lại cho mỗi caregiver
     * 
     * @see AlertService#createSosAlert - Business logic
     */
    @PostMapping("/sos")
    public ResponseEntity<ApiResponse<AlertDto>> sos(@RequestBody Map<String, Object> body) {
        // Parse request body để lấy elderly ID
        Long elderlyId = Long.valueOf(body.get("elderlyId").toString());
        // Lấy GPS latitude (nếu có)
        BigDecimal lat = body.get("latitude") != null ? new BigDecimal(body.get("latitude").toString()) : null;
        // Lấy GPS longitude (nếu có)
        BigDecimal lng = body.get("longitude") != null ? new BigDecimal(body.get("longitude").toString()) : null;

        // Gọi service để tạo SOS alert (sẽ gửi push + WebSocket cho tất cả caregiver)
        Alert alert = alertService.createSosAlert(elderlyId, lat, lng);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(AlertDto.fromEntity(alert)));
    }

    /**
     * Lấy danh sách cảnh báo của một người giám hộ (CHỨC NĂNG 5)
     * 
     * Caregiver có thể xem tất cả alerts (SOS, check-in, v.v.)
     * Sắp xếp: Mới nhất trước
     * 
     * @param caregiverId - ID của người giám hộ (required)
     * @param limit - Số lượng alerts tối đa (default: 50)
     *                Ví dụ: limit=20 → Lấy 20 alerts mới nhất
     * 
     * @return ResponseEntity chứa List<AlertDto>:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": [
     *             {
     *               "id": 1,
     *               "alertType": "SOS",
     *               "title": "🆘 SOS Khẩn cấp",
     *               "message": "Người cao tuổi đã bấm nút khẩn cấp",
     *               "isRead": false,
     *               "createdAt": "2024-01-15 14:30:45"
     *             },
     *             {
     *               "id": 2,
     *               "alertType": "CHECK_IN_MISSING",
     *               "title": "Cảnh báo điểm danh",
     *               "message": "Nguyễn Văn A chưa điểm danh trong hôm nay",
     *               "isRead": true,
     *               "createdAt": "2024-01-15 10:00:00"
     *             }
     *           ]
     *         }
     * 
     * Database Query:
     *   SELECT * FROM alerts
     *   WHERE caregiver_id = ?
     *   ORDER BY created_at DESC
     *   LIMIT 50
     * 
     * API Example:
     *   GET /api/alerts/caregiver/5?limit=20
     *   → Lấy 20 cảnh báo mới nhất của caregiver#5
     * 
     * @see AlertService#getAlertsByCaregiver - Query DB
     */
    @GetMapping("/caregiver/{caregiverId}")
    public ResponseEntity<ApiResponse<List<AlertDto>>> getByCaregiver(@PathVariable Long caregiverId,
                                                                      @RequestParam(defaultValue = "50") int limit) {
        // Query alerts từ DB (mới nhất trước, giới hạn limit)
        List<Alert> list = alertService.getAlertsByCaregiver(caregiverId, limit);
        // Chuyển Entity sang DTO
        return ResponseEntity.ok(ApiResponse.success(list.stream().map(AlertDto::fromEntity).toList()));
    }

    /**
     * Đếm số lượng cảnh báo chưa đọc (CHỨC NĂNG 5)
     * 
     * Dùng để hiển thị badge/counter trên app (ví dụ: "3 unread alerts")
     * 
     * @param caregiverId - ID của người giám hộ
     * 
     * @return ResponseEntity chứa số lượng unread:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": 3
     *         }
     * 
     * Database Query:
     *   SELECT COUNT(*) FROM alerts
     *   WHERE caregiver_id = ? AND is_read = false
     * 
     * @see AlertService#getUnreadCount - Query DB
     */
    @GetMapping("/caregiver/{caregiverId}/unread-count")
    public ResponseEntity<ApiResponse<Long>> getUnreadCount(@PathVariable Long caregiverId) {
        // Đếm alerts chưa đọc
        long count = alertService.getUnreadCount(caregiverId);
        // Trả về số lượng
        return ResponseEntity.ok(ApiResponse.success(count));
    }

    /**
     * Đánh dấu cảnh báo đã đọc (CHỨC NĂNG 5)
     * 
     * Khi caregiver mở/xem chi tiết cảnh báo, gọi API này
     * để cập nhật is_read = true
     * 
     * @param id - ID của alert cần đánh dấu
     * 
     * @return ResponseEntity:
     *         Status 200: Thành công
     *         Body: {
     *           "success": true,
     *           "data": "Đã đánh dấu đọc",
     *           "message": "OK"
     *         }
     * 
     * Database:
     *   UPDATE alerts SET is_read = true WHERE id = ?
     * 
     * Side Effects:
     *   - Giảm unread count
     *   - Badge counter trên app sẽ giảm
     * 
     * @see AlertService#markAsRead - Update DB
     */
    @PutMapping("/{id}/read")
    public ResponseEntity<ApiResponse<String>> markAsRead(@PathVariable Long id) {
        // Cập nhật is_read = true
        alertService.markAsRead(id);
        // Trả về thông báo thành công
        return ResponseEntity.ok(ApiResponse.success("Đã đánh dấu đọc", "OK"));
    }
}
