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
 * AlertService - Business Logic cho cảnh báo & SOS
 * 
 * Liên quan đến các chức năng:
 *   - Chức năng 5: Gửi cảnh báo khẩn cấp đến người giám hộ
 *   - Chức năng 6: Gửi vị trí GPS khi SOS
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 * 
 * Các phương thức chính:
 *   - createAlert(...): Tạo cảnh báo chung (có thể SOS, CHECK_IN_MISSING, etc.)
 *   - createSosAlert(...): Tạo SOS khẩn cấp kèm GPS
 *   - getAlertsByCaregiver(...): Lấy danh sách alerts cho caregiver
 *   - getUnreadCount(...): Đếm alerts chưa đọc
 *   - markAsRead(...): Đánh dấu alert đã đọc
 * 
 * Flow tổng quát:
 *   1. Tìm elderly từ elderlyId
 *   2. Tìm tất cả caregivers của elderly từ ElderlyCaregiver relationship
 *   3. Tạo Alert record cho mỗi caregiver
 *   4. Gửi push notification tới từng caregiver (qua Firebase)
 *   5. Gửi real-time WebSocket message (qua SimpMessagingTemplate)
 * 
 * Dependencies:
 *   - AlertRepository: CRUD alerts
 *   - UserRepository: Tìm kiếm elderly & caregivers
 *   - ElderlyCaregiverRepository: Lấy danh sách caregiver của elderly
 *   - PushService: Gửi push notification (Firebase Cloud Messaging)
 *   - SimpMessagingTemplate: Gửi WebSocket messages (STOMP)
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class AlertService {

    // ==================== Repositories ====================
    private final AlertRepository alertRepository;
    private final UserRepository userRepository;
    private final ElderlyCaregiverRepository elderlyCaregiverRepository;
    private final PushService pushService;
    private final SimpMessagingTemplate messagingTemplate;  // Dùng cho WebSocket/STOMP

    /**
     * Tạo cảnh báo chung (CHỨC NĂNG 5 & 6)
     * 
     * Method này là hàm chung để tạo bất kỳ loại cảnh báo nào:
     *   - SOS (khẩn cấp)
     *   - CHECK_IN_MISSING (không điểm danh)
     *   - MEDICATION_REMINDER (nhắc nhở uống thuốc - nếu có)
     *   - v.v.
     * 
     * @param elderlyId - ID của người cao tuổi
     * @param type - Loại cảnh báo (SOS, CHECK_IN_MISSING, etc.)
     *               @see AlertType enum
     * @param title - Tiêu đề cảnh báo (ví dụ: "🆘 SOS Khẩn cấp")
     * @param message - Nội dung chi tiết (ví dụ: "Người cao tuổi đã bấm nút khẩn cấp")
     * @param lat - Latitude GPS (hoặc null nếu không có GPS)
     * @param lng - Longitude GPS (hoặc null)
     * 
     * @return Alert - Alert đầu tiên được tạo (nếu có nhiều caregiver)
     * 
     * Flow chi tiết:
     *   1. Tìm elderly từ userRepository với elderlyId
     *      Nếu không tìm → throw RuntimeException
     *   
     *   2. Tìm tất cả ElderlyCaregiver relationships của elderly
     *      Query: SELECT caregiver FROM ElderlyCaregiver WHERE elderly = ?
     *      Tạo List<User> từ kết quả
     *   
     *   3. Lặp qua từng caregiver, tạo Alert:
     *      Alert alert = Alert.builder()
     *        .elderly(elderly)                 // Liên kết elderly
     *        .caregiver(caregiver)             // Liên kết caregiver
     *        .alertType(type)                  // Loại: SOS, CHECK_IN_MISSING
     *        .title(title)                     // Tiêu đề
     *        .message(message)                 // Nội dung
     *        .latitude(lat)                    // GPS latitude (nếu có)
     *        .longitude(lng)                   // GPS longitude (nếu có)
     *        .isRead(false)                    // Chưa đọc (mặc định)
     *        .build()
     *      alert = alertRepository.save(alert)  // INSERT vào DB
     *   
     *   4. Nếu type = SOS:
     *      - Gọi pushService.sendToUsers() để gửi push notification
     *      - Include GPS coordinates trong notification payload
     *      - Gửi tới tất cả caregiver
     *   
     *   5. Gửi real-time WebSocket message:
     *      messagingTemplate.convertAndSend("/topic/alerts/{caregiverId}", AlertDto)
     *      → Nếu caregiver đang xem app, sẽ nhận ngay (không cần polling)
     * 
     * Database:
     *   INSERT INTO alerts (elderly_id, caregiver_id, alert_type, title, message, latitude, longitude, is_read, created_at)
     *   VALUES (?, ?, ?, ?, ?, ?, ?, false, NOW())
     *   -- Lặp lại cho mỗi caregiver
     * 
     * Side Effects:
     *   - INSERT records vào DB (1 cho mỗi caregiver)
     *   - Gửi Firebase push notification tới device của caregiver
     *   - Gửi WebSocket message (real-time update)
     *   - Có thể trigger audio/vibration notification trên phone
     * 
     * Push Notification Payload (nếu SOS):
     *   {
     *     "type": "SOS",
     *     "elderlyName": "Nguyễn Văn A",
     *     "elderlyId": 10,
     *     "lat": 10.7769,
     *     "lng": 106.7009
     *   }
     * 
     * Ví dụ gọi:
     *   createAlert(10L, AlertType.SOS, "🆘 SOS Khẩn cấp",
     *              "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!",
     *              new BigDecimal("10.7769"), new BigDecimal("106.7009"))
     * 
     * @throws RuntimeException("Không tìm thấy người cao tuổi") nếu elderlyId không tồn tại
     */
    public Alert createAlert(Long elderlyId, AlertType type, String title, String message, BigDecimal lat, BigDecimal lng) {
        // ========== Bước 1: Tìm elderly từ DB ==========
        User elderly = userRepository.findById(elderlyId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy người cao tuổi"));

        // ========== Bước 2: Tìm tất cả caregivers của elderly ==========
        // Query: SELECT caregiver FROM ElderlyCaregiver WHERE elderly = ?
        List<User> caregivers = elderlyCaregiverRepository.findByElderly(elderly).stream()
                .map(ec -> ec.getCaregiver())  // Lấy caregiver từ relationship
                .toList();

        // ========== Bước 3: Tạo Alert cho mỗi caregiver ==========
        Alert firstAlert = null;  // Để trả về sau
        for (User caregiver : caregivers) {
            // Tạo Alert entity
            Alert alert = Alert.builder()
                    .elderly(elderly)                    // Liên kết elderly
                    .caregiver(caregiver)                // Liên kết caregiver (mỗi caregiver 1 alert)
                    .alertType(type)                     // Loại: SOS, CHECK_IN_MISSING
                    .title(title)                        // Tiêu đề
                    .message(message)                    // Nội dung
                    .latitude(lat)                       // GPS lat (nếu có)
                    .longitude(lng)                      // GPS lng (nếu có)
                    .build();                            // isRead=false (mặc định)
            
            // INSERT vào DB
            alert = alertRepository.save(alert);
            
            // Lưu alert đầu tiên để trả về
            if (firstAlert == null) firstAlert = alert;

            // ========== Bước 4: Gửi real-time WebSocket message ==========
            try {
                // Gửi đến /topic/alerts/{caregiverId} - caregiver sẽ nhận ngay nếu đang kết nối
                messagingTemplate.convertAndSend("/topic/alerts/" + caregiver.getId(), AlertDto.fromEntity(alert));
            } catch (Exception ignored) {
                // Bỏ qua nếu lỗi WebSocket (ví dụ: caregiver offline)
            }
        }

        // ========== Bước 5: Gửi push notification nếu SOS ==========
        if (type == AlertType.SOS && !caregivers.isEmpty()) {
            // Tạo message kèm GPS (nếu có)
            String locMsg = message;
            if (lat != null && lng != null) {
                // Thêm GPS vào message: "Vị trí: 10.7769, 106.7009"
                locMsg += " Vị trí: " + lat.stripTrailingZeros().toPlainString() + ", " + lng.stripTrailingZeros().toPlainString();
            }
            
            // Lấy danh sách ID của tất cả caregivers
            List<Long> caregiverIds = caregivers.stream().map(User::getId).collect(Collectors.toList());
            
            // Gửi push notification qua Firebase Cloud Messaging
            pushService.sendToUsers(caregiverIds, title, locMsg,
                    Map.of(
                            "type", "SOS",                                      // Loại: SOS
                            "elderlyName", elderly.getFullName(),               // Tên người cao tuổi
                            "elderlyId", elderlyId,                             // ID người cao tuổi
                            "lat", lat != null ? lat.doubleValue() : 0,        // GPS latitude
                            "lng", lng != null ? lng.doubleValue() : 0         // GPS longitude
                    ));
        }
        
        // Trả về alert đầu tiên
        return firstAlert;
    }

    /**
     * Tạo SOS khẩn cấp kèm vị trí GPS (CHỨC NĂNG 5 & 6)
     * 
     * Shortcut method để tạo cảnh báo SOS cụ thể
     * Tương đương: createAlert(..., AlertType.SOS, ...)
     * 
     * @param elderlyId - ID của người cao tuổi
     * @param lat - Latitude GPS
     * @param lng - Longitude GPS
     * 
     * @return Alert - SOS alert mới tạo
     * 
     * Side Effects:
     *   - Tạo SOS alert (1 cho mỗi caregiver)
     *   - Gửi push notification "🆘 SOS Khẩn cấp"
     *   - Kèm GPS coordinates
     *   - Gửi WebSocket message real-time
     * 
     * @see #createAlert(Long, AlertType, String, String, BigDecimal, BigDecimal)
     */
    public Alert createSosAlert(Long elderlyId, BigDecimal lat, BigDecimal lng) {
        // Gọi createAlert với type=SOS, tiêu đề & message cụ thể
        return createAlert(elderlyId, AlertType.SOS, 
                "🆘 SOS Khẩn cấp",
                "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!", 
                lat, lng);
    }

    /**
     * Lấy danh sách cảnh báo của người giám hộ (CHỨC NĂNG 5)
     * 
     * Trả về paginated list alerts, sắp xếp mới nhất trước
     * 
     * @param caregiverId - ID của người giám hộ
     * @param limit - Số lượng tối đa (ví dụ: 50)
     * 
     * @return List<Alert> - Danh sách alerts (sắp xếp DESC theo createdAt)
     * 
     * Database Query:
     *   SELECT * FROM alerts
     *   WHERE caregiver_id = ?
     *   ORDER BY created_at DESC
     *   LIMIT limit
     * 
     * Ví dụ:
     *   getAlertsByCaregiver(5L, 20)  // Lấy 20 alerts mới nhất của caregiver#5
     * 
     * @see AlertRepository#findByCaregiverIdOrderByCreatedAtDesc
     */
    public List<Alert> getAlertsByCaregiver(Long caregiverId, int limit) {
        // Query paginated alerts (mới nhất trước, limit limit)
        return alertRepository.findByCaregiverIdOrderByCreatedAtDesc(caregiverId, PageRequest.of(0, limit));
    }

    /**
     * Đếm số cảnh báo chưa đọc (CHỨC NĂNG 5)
     * 
     * Dùng để hiển thị badge số lượng (ví dụ: "3 unread")
     * 
     * @param caregiverId - ID của người giám hộ
     * 
     * @return long - Số lượng alerts chưa đọc (isRead = false)
     * 
     * Database Query:
     *   SELECT COUNT(*) FROM alerts
     *   WHERE caregiver_id = ? AND is_read = false
     * 
     * @see AlertRepository#countByCaregiverIdAndIsReadFalse
     */
    public long getUnreadCount(Long caregiverId) {
        // Đếm alerts chưa đọc
        return alertRepository.countByCaregiverIdAndIsReadFalse(caregiverId);
    }

    /**
     * Đánh dấu cảnh báo đã đọc (CHỨC NĂNG 5)
     * 
     * Khi caregiver xem chi tiết cảnh báo, gọi API để đánh dấu
     * Sau đó, cảnh báo sẽ không được đếm trong "unread count"
     * 
     * @param alertId - ID của cảnh báo
     * 
     * Database:
     *   UPDATE alerts SET is_read = true WHERE id = ?
     * 
     * Side Effects:
     *   - Cập nhật is_read = true
     *   - Giảm unread count (getUnreadCount() sẽ trả về số ít hơn)
     */
    public void markAsRead(Long alertId) {
        // Tìm alert, nếu tìm thấy → cập nhật is_read = true
        alertRepository.findById(alertId).ifPresent(alert -> {
            alert.setIsRead(true);              // Cập nhật field
            alertRepository.save(alert);        // Save vào DB
        });
    }
}
