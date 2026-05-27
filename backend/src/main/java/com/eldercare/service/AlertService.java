package com.eldercare.service;

import com.eldercare.model.Alert;
import com.eldercare.model.User;
import com.eldercare.model.enums.AlertType;
import com.eldercare.repository.AlertRepository;
import com.eldercare.repository.ElderlyCaregiverRepository;
import com.eldercare.repository.UserRepository;
import com.eldercare.dto.AlertDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * AlertService - Business logic cho cảnh báo & SOS (Chức năng 5, 6, 7)
 * 
 * Mục đích:
 *   - Chức năng 5: Gửi cảnh báo khẩn cấp đến người giám hộ (SOS)
 *   - Chức năng 6: Gửi vị trí GPS khi SOS
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày (via DailyCheckinAlertScheduler)
 * 
 * Alert Types:
 *   - SOS: Nút khẩn cấp → Gửi ngay cho caregiver
 *   - CHECK_IN_MISSING: Không check-in cả ngày → Gửi tối hôm đó
 *   - MEDICATION_MISSING: Quên uống thuốc → Gửi sau 1h không xác nhận
 * 
 * Các phương thức chính:
 *   1. createAlert(): Tạo cảnh báo chung (dùng cho tất cả alert types)
 *   2. createSosAlert(): Tạo SOS + gửi GPS (chức năng 5, 6)
 *   3. getAlertsByCaregiver(): Lấy danh sách cảnh báo
 *   4. markAsRead(): Đánh dấu cảnh báo đã đọc
 * 
 * Real-time Features:
 *   - WebSocket (STOMP): Broadcast cảnh báo ngay khi tạo → caregiver nhận realtime
 *   - Push Notification (Firebase/Expo): Gửi khi elderly SOS → caregiver được notify
 * 
 * Database Schema:
 *   - alerts: id, elderly_id, caregiver_id, alert_type, title, message, latitude, longitude, is_read, created_at
 * 
 * Cascade Delete:
 *   - Xóa elderly → xóa tất cả alerts liên quan
 * 
 * Dependencies:
 *   - AlertRepository: Query/Save alerts
 *   - UserRepository: Lấy user (elderly, caregiver)
 *   - ElderlyCaregiverRepository: Tìm toàn bộ caregiver của 1 elderly
 *   - PushService: Gửi push notification (Firebase/Expo)
 *   - SimpMessagingTemplate: WebSocket broadcast (STOMP)
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class AlertService {

    // Repository để truy vấn & lưu alert
    private final AlertRepository alertRepository;
    // Repository để lấy thông tin user (elderly, caregiver)
    private final UserRepository userRepository;
    // Repository để tìm danh sách caregiver của 1 elderly
    private final ElderlyCaregiverRepository elderlyCaregiverRepository;
    // Service để gửi push notification (Firebase/Expo)
    private final PushService pushService;
    // WebSocket template để broadcast realtime alert đến caregiver
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * Tạo cảnh báo chung cho tất cả loại (CHỨC NĂNG 5, 6, 7)
     * 
     * Tạo alert record cho từng caregiver của elderly
     * Gửi realtime WebSocket + push notification (nếu là SOS)
     * 
     * @param elderlyId - ID của elderly gửi cảnh báo
     * @param type - Loại cảnh báo: SOS, CHECK_IN_MISSING, MEDICATION_MISSING
     * @param title - Tiêu đề (ví dụ: "🆘 SOS Khẩn cấp")
     * @param message - Nội dung (ví dụ: "Người cao tuổi cần giúp đỡ ngay")
     * @param lat - GPS latitude (nếu là SOS hoặc có location)
     * @param lng - GPS longitude (nếu là SOS hoặc có location)
     * 
     * @return Alert object (record của caregiver đầu tiên được tạo)
     * 
     * Database:
     *   1. Tìm toàn bộ caregiver của elderly
     *   2. Với mỗi caregiver:
     *      INSERT INTO alerts (elderly_id, caregiver_id, alert_type, title, message, latitude, longitude, is_read, created_at)
     *      VALUES (?, ?, ?, ?, ?, ?, ?, false, NOW())
     * 
     * Real-time Communication:
     *   A. WebSocket (Caregiver nhận ngay, nếu online):
     *      - messagingTemplate.convertAndSend("/topic/alerts/{caregiverId}", alert)
     *      - Caregiver subscribe "/topic/alerts/{caregiverId}"
     *      - Nhận ngay (no delay, caregiver online mới thấy)
     *   
     *   B. Push Notification (SOS only):
     *      - Nếu type = SOS → gọi pushService.sendToUsers()
     *      - Firebase Cloud Messaging (FCM) hoặc Expo push
     *      - Caregiver nhận notification ngay cả khi app đóng
     * 
     * Flow:
     *   1. Lấy elderly từ DB (throw error nếu không tồn tại)
     *   2. Tìm toàn bộ caregiver của elderly (via ElderlyCaregiverRepository)
     *   3. Với mỗi caregiver:
     *      a. Tạo Alert record
     *      b. Lưu vào DB
     *      c. Gửi WebSocket realtime → caregiver
     *   4. Nếu là SOS:
     *      a. Tạo message với GPS location
     *      b. Gửi push notification đến tất cả caregiver
     *      c. Push notification chứa: elderly name, elderly ID, lat, lng
     *   5. Return first alert
     * 
     * Push Notification Content (SOS):
     *   {
     *     "title": "🆘 SOS Khẩn cấp",
     *     "body": "Người cao tuổi {name} cần giúp đỡ ngay. Vị trí: 10.7769, 106.7009",
     *     "data": {
     *       "type": "SOS",
     *       "elderlyName": "Nguyễn Văn A",
     *       "elderlyId": 10,
     *       "lat": 10.7769,
     *       "lng": 106.7009
     *     }
     *   }
     * 
     * Alert Types:
     *   - SOS: Elderly bấm nút khẩn cấp → Send push + WebSocket
     *   - CHECK_IN_MISSING: Elderly không check-in cả ngày (lúc ~22h) → WebSocket only
     *   - MEDICATION_MISSING: Elderly không xác nhận uống thuốc sau 1h → WebSocket only
     * 
     * WebSocket Topic Explained:
     *   - Caregiver A subscribe: "/topic/alerts/5" (caregiverId=5)
     *   - Elderly B tạo SOS → create alert cho caregiver A
     *   - Server gửi: messagingTemplate.convertAndSend("/topic/alerts/5", alert)
     *   - Caregiver A nhận ngay (nếu WebSocket connected)
     * 
     * Exception Handling:
     *   - WebSocket send có thể fail nếu caregiver offline → bỏ qua (try-catch)
     *   - Push notification có thể fail → bỏ qua
     * 
     * @see AlertRepository#save(Alert) - Lưu vào DB
     * @see SimpMessagingTemplate#convertAndSend - WebSocket broadcast
     * @see PushService#sendToUsers - Push notification (Firebase/Expo)
     */
    public Alert createAlert(Long elderlyId, AlertType type, String title, String message, BigDecimal lat, BigDecimal lng) {
        // Lấy elderly từ DB (throw error nếu không tồn tại)
        User elderly = userRepository.findById(elderlyId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy người cao tuổi"));

        // Tìm toàn bộ caregiver của elderly (thông qua ElderlyCaregiverRelationship)
        List<User> caregivers = elderlyCaregiverRepository.findByElderly(elderly).stream()
                .map(ec -> ec.getCaregiver())
                .toList();

        // Biến để return first alert (nếu có multiple caregivers)
        Alert firstAlert = null;
        // Tạo alert cho mỗi caregiver
        for (User caregiver : caregivers) {
            // Tạo Alert object với tất cả thông tin
            Alert alert = Alert.builder()
                    .elderly(elderly)
                    .caregiver(caregiver)
                    .alertType(type)
                    .title(title)
                    .message(message)
                    .latitude(lat)
                    .longitude(lng)
                    .build();
            // Lưu vào DB (auto-set is_read=false, created_at=NOW())
            alert = alertRepository.save(alert);
            // Lưu first alert để return sau
            if (firstAlert == null) firstAlert = alert;

            // Gửi WebSocket realtime cho caregiver (nếu caregiver online)
            // Caregiver subscribe "/topic/alerts/{caregiverId}" sẽ nhận ngay
            try {
                messagingTemplate.convertAndSend("/topic/alerts/" + caregiver.getId(), AlertDto.fromEntity(alert));
            } catch (Exception ignored) {
                // Bỏ qua exception nếu WebSocket gửi fail (caregiver offline)
            }
        }

        // Nếu là SOS → gửi push notification (caregiver offline cũng được notify)
        if (type == AlertType.SOS && !caregivers.isEmpty()) {
            // Tạo message với GPS location
            String locMsg = message;
            if (lat != null && lng != null) {
                // Append GPS coordinates vào message
                locMsg += " Vị trí: " + lat.stripTrailingZeros().toPlainString() + ", " + lng.stripTrailingZeros().toPlainString();
            }
            // Lấy list caregiverIds để gửi push
            List<Long> caregiverIds = caregivers.stream().map(User::getId).collect(Collectors.toList());
            // Gửi push notification (Firebase/Expo)
            // Push notification chứa metadata để mobile app xử lý
            pushService.sendToUsers(caregiverIds, title, locMsg,
                    Map.of("type", "SOS", 
                           "elderlyName", elderly.getFullName(), 
                           "elderlyId", elderlyId,
                           "lat", lat != null ? lat.doubleValue() : 0, 
                           "lng", lng != null ? lng.doubleValue() : 0));
        }
        // Return first alert
        return firstAlert;
    }

    /**
     * Tạo SOS alert (CHỨC NĂNG 5, 6)
     * 
     * Shortcut method để tạo SOS alert
     * Elderly bấm nút khẩn cấp → gọi method này với GPS location
     * 
     * @param elderlyId - ID của elderly cần giúp đỡ
     * @param lat - GPS latitude (nơi elderly đang ở)
     * @param lng - GPS longitude
     * 
     * @return Alert object (SOS alert created)
     * 
     * API Flow:
     *   1. Elderly mở app → bấm SOS button
     *   2. App gọi AlertController.sos() với lat, lng (từ GPS)
     *   3. Controller gọi alertService.createSosAlert(elderlyId, lat, lng)
     *   4. Service tạo Alert + gửi WebSocket + push notification
     *   5. Caregiver nhận ngay (online hoặc offline)
     * 
     * @see #createAlert(Long, AlertType, String, String, BigDecimal, BigDecimal)
     * @see AlertController#sos(Long, BigDecimal, BigDecimal) - API endpoint
     */
    public Alert createSosAlert(Long elderlyId, BigDecimal lat, BigDecimal lng) {
        // Gọi createAlert() với type=SOS, title & message tiêu chuẩn
        return createAlert(elderlyId, AlertType.SOS, "🆘 SOS Khẩn cấp",
                "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!", lat, lng);
    }

    /**
     * Lấy danh sách cảnh báo của caregiver (CHỨC NĂNG 5, 6, 7)
     * 
     * Caregiver xem: Đã nhận cảnh báo nào? Từ elderly nào? Lúc mấy giờ?
     * Kết quả được sắp xếp theo thời gian (mới nhất trước)
     * Pagination: Chỉ lấy {limit} alerts gần nhất
     * 
     * @param caregiverId - ID của caregiver
     * @param limit - Số lượng alerts tối đa (ví dụ: 30 = 30 alerts gần nhất)
     * 
     * @return List<Alert>:
     *         [
     *           {
     *             "id": 5,
     *             "elderlyName": "Nguyễn Văn A",
     *             "alertType": "SOS",
     *             "title": "🆘 SOS Khẩn cấp",
     *             "message": "...",
     *             "isRead": false,
     *             "latitude": 10.7769,
     *             "longitude": 106.7009,
     *             "createdAt": "2024-01-15 14:30:00"
     *           },
     *           {
     *             "id": 4,
     *             "elderlyName": "Trần Thị B",
     *             "alertType": "MEDICATION_MISSING",
     *             "title": "Quên uống thuốc",
     *             "message": "...",
     *             "isRead": true,
     *             "createdAt": "2024-01-15 10:00:00"
     *           }
     *         ]
     * 
     * Database:
     *   SELECT * FROM alerts
     *   WHERE caregiver_id = ?
     *   ORDER BY created_at DESC
     *   LIMIT 30
     * 
     * Use Cases:
     *   - Caregiver muốn xem lịch sử tất cả cảnh báo
     *   - Phát hiện: Elderly thường SOS vào lúc nào?
     *   - Phát hiện: Elderly thường quên uống thuốc vào ngày nào?
     * 
     * Pagination:
     *   - First call: getAlertsByCaregiver(caregiverId, 30) → 30 newest
     *   - Next page: getAlertsByCaregiver(caregiverId, 60) → 60 newest (load more)
     * 
     * @see AlertRepository#findByCaregiverIdOrderByCreatedAtDesc - Query DB
     * @see #getUnreadCount(Long) - Lấy số alerts chưa đọc
     * @see #markAsRead(Long) - Đánh dấu alert đã đọc
     */
    public List<Alert> getAlertsByCaregiver(Long caregiverId, int limit) {
        // Query alerts theo caregiver_id, sắp xếp mới nhất trước, limit {limit} records
        return alertRepository.findByCaregiverIdOrderByCreatedAtDesc(caregiverId, PageRequest.of(0, limit));
    }

    /**
     * Lấy số lượng cảnh báo chưa đọc (CHỨC NĂNG 5, 6, 7)
     * 
     * Caregiver muốn biết: Có bao nhiêu cảnh báo chưa đọc?
     * Dùng để hiển thị badge trên app (ví dụ: "Alerts (5)" = 5 unread)
     * 
     * @param caregiverId - ID của caregiver
     * 
     * @return Số lượng alerts chưa đọc (is_read=false)
     * 
     * Database:
     *   SELECT COUNT(*) FROM alerts
     *   WHERE caregiver_id = ? AND is_read = false
     * 
     * Example:
     *   long unreadCount = alertService.getUnreadCount(5);
     *   // Trả về: 3 (caregiver#5 có 3 alerts chưa đọc)
     * 
     * @see #markAsRead(Long) - Đánh dấu alert đã đọc (khi caregiver view)
     */
    public long getUnreadCount(Long caregiverId) {
        // Count alerts có is_read=false
        return alertRepository.countByCaregiverIdAndIsReadFalse(caregiverId);
    }

    /**
     * Đánh dấu cảnh báo đã đọc (CHỨC NĂNG 5, 6, 7)
     * 
     * Caregiver click vào cảnh báo → app gọi method này
     * Đánh dấu is_read=true → không hiển thị badge số unread nữa
     * 
     * @param alertId - ID của alert cần mark as read
     * 
     * Database:
     *   UPDATE alerts
     *   SET is_read = true
     *   WHERE id = ?
     * 
     * Flow:
     *   1. Caregiver app nhận click trên 1 alert
     *   2. App gọi AlertController.markAsRead(alertId)
     *   3. Controller gọi alertService.markAsRead(alertId)
     *   4. Service cập nhật DB: is_read = true
     *   5. Caregiver không còn thấy alert này trong "unread count"
     * 
     * Side Effects:
     *   - Đánh dấu alert là đã đọc
     *   - unreadCount giảm đi 1
     * 
     * Example:
     *   alertService.markAsRead(5); // Mark alert#5 as read
     *   long unread = alertService.getUnreadCount(caregiverId);
     *   // unread giảm đi 1
     * 
     * @see #getUnreadCount(Long) - Lấy số unread alerts
     */
    public void markAsRead(Long alertId) {
        // Lấy alert từ DB (nếu tồn tại)
        alertRepository.findById(alertId).ifPresent(alert -> {
            // Đánh dấu is_read = true
            alert.setIsRead(true);
            // Lưu vào DB
            alertRepository.save(alert);
        });
    }
}
