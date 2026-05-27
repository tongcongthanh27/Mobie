import api from './client';

/**
 * alerts.js - API client cho cảnh báo & SOS (Chức năng 5, 6, 7)
 * 
 * Mục đích:
 *   - Chức năng 5: Gửi cảnh báo khẩn cấp đến người giám hộ (SOS)
 *   - Chức năng 6: Gửi vị trí GPS khi SOS
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 * 
 * Các API chính:
 *   - sendSos(): Elderly bấm SOS → gửi vị trí GPS
 *   - getByCaregiver(): Caregiver xem danh sách cảnh báo
 *   - getUnreadCount(): Lấy số cảnh báo chưa đọc
 *   - markAsRead(): Đánh dấu cảnh báo đã đọc
 * 
 * Alert Types:
 *   - SOS: Nút khẩn cấp → Push notification ngay
 *   - CHECK_IN_MISSING: Không check-in cả ngày → Alert lúc ~22h
 *   - MEDICATION_MISSING: Quên uống thuốc → Alert sau 1h deadline
 * 
 * Usage:
 *   import * as alertsAPI from '@/api/alerts';
 *   
 *   // Gửi SOS
 *   await alertsAPI.sendSos(10, 10.7769, 106.7009);
 *   
 *   // Xem cảnh báo
 *   const alerts = await alertsAPI.getByCaregiver(5, 50);
 *   
 *   // Đánh dấu đã đọc
 *   await alertsAPI.markAsRead(1);
 */

/**
 * Gửi SOS cấp cứu (CHỨC NĂNG 5, 6)
 * 
 * Elderly bấm nút SOS → gửi vị trí GPS cho caregiver
 * Caregiver được notify realtime (WebSocket) + push notification
 * 
 * @param {number} elderlyId - ID của elderly cần giúp đỡ
 * @param {number} latitude - GPS latitude (nơi elderly đang ở)
 * @param {number} longitude - GPS longitude
 * 
 * @returns {Promise<Alert>}
 *          {
 *            "id": 5,
 *            "elderlyId": 10,
 *            "alertType": "SOS",
 *            "title": "🆘 SOS Khẩn cấp",
 *            "message": "Người cao tuổi đã bấm nút khẩn cấp. Vui lòng kiểm tra ngay!",
 *            "latitude": 10.7769,
 *            "longitude": 106.7009,
 *            "isRead": false,
 *            "createdAt": "2024-01-15 14:30:00"
 *          }
 * 
 * API Endpoint:
 *   POST /api/alerts/sos
 *   Body: {
 *     "elderlyId": 10,
 *     "latitude": 10.7769,
 *     "longitude": 106.7009
 *   }
 * 
 * Real-time Communication:
 *   A. WebSocket (Caregiver nhận ngay, nếu app online):
 *      - Gửi đến: /topic/alerts/{caregiverId}
 *      - Caregiver nhận ngay (không delay)
 *   
 *   B. Push Notification (Caregiver offline cũng được notify):
 *      - Firebase Cloud Messaging hoặc Expo push
 *      - Title: "🆘 SOS Khẩn cấp"
 *      - Body: "Nguyễn Văn A cần giúp đỡ. Vị trí: 10.7769, 106.7009"
 *      - Metadata: { type: "SOS", lat, lng, elderlyId, elderlyName }
 * 
 * Flow:
 *   1. Elderly app: Lấy GPS location (requestPermissions)
 *   2. Elderly bấm SOS button
 *   3. App gọi sendSos(elderlyId, lat, lng)
 *   4. Backend tạo alert + broadcast WebSocket + gửi push
 *   5. Caregiver nhận ngay (online hoặc offline)
 * 
 * Caregiver Action:
 *   - Xem vị trí elderly trên map
 *   - Gọi emergency services (nếu cần)
 *   - Mark alert as read
 * 
 * Example:
 *   // Elderly bấm SOS
 *   try {
 *     const alert = await sendSos(10, 10.7769, 106.7009);
 *     console.log("SOS sent:", alert.id);
 *   } catch (error) {
 *     console.error("Failed to send SOS:", error);
 *   }
 */
export const sendSos = (elderlyId, latitude, longitude) =>
  api.post('/alerts/sos', { elderlyId, latitude, longitude });

/**
 * Lấy danh sách cảnh báo của caregiver (CHỨC NĂNG 5, 6, 7)
 * 
 * Caregiver xem: Đã nhận cảnh báo nào? Từ elderly nào? Lúc mấy giờ?
 * Sắp xếp theo thời gian (mới nhất trước)
 * 
 * @param {number} caregiverId - ID của caregiver
 * @param {number} [limit=50] - Số lượng alerts tối đa (default: 50)
 * 
 * @returns {Promise<Alert[]>}
 *          [
 *            {
 *              "id": 5,
 *              "elderlyId": 10,
 *              "elderlyName": "Nguyễn Văn A",
 *              "alertType": "SOS",
 *              "title": "🆘 SOS Khẩn cấp",
 *              "message": "...",
 *              "isRead": false,
 *              "latitude": 10.7769,
 *              "longitude": 106.7009,
 *              "createdAt": "2024-01-15 14:30:00"
 *            },
 *            {
 *              "id": 4,
 *              "elderlyId": 11,
 *              "elderlyName": "Trần Thị B",
 *              "alertType": "MEDICATION_MISSING",
 *              "title": "Quên uống thuốc",
 *              "message": "...",
 *              "isRead": true,
 *              "createdAt": "2024-01-15 10:00:00"
 *            }
 *          ]
 * 
 * API Endpoint:
 *   GET /api/alerts/caregiver/{caregiverId}?limit={limit}
 * 
 * Pagination:
 *   - First call: getByCaregiver(5, 50) → 50 newest alerts
 *   - Next page: getByCaregiver(5, 100) → 100 newest alerts (load more)
 * 
 * Alert Types:
 *   - SOS: Nút khẩn cấp
 *   - CHECK_IN_MISSING: Không check-in cả ngày
 *   - MEDICATION_MISSING: Quên uống thuốc
 * 
 * Use Cases:
 *   - Caregiver xem lịch sử tất cả cảnh báo
 *   - Phát hiện pattern: Elderly nào hay SOS?
 *   - Monitor: Elderly có compliance tốt không?
 * 
 * Example:
 *   // Xem 50 alerts gần nhất
 *   const alerts = await getByCaregiver(5, 50);
 *   
 *   // Hiển thị trên Alerts screen
 *   alerts.forEach(alert => {
 *     console.log(`${alert.title} (${alert.isRead ? 'read' : 'unread'})`);
 *   });
 */
export const getByCaregiver = (caregiverId, limit = 50) =>
  api.get(`/alerts/caregiver/${caregiverId}?limit=${limit}`);

/**
 * Lấy số lượng cảnh báo chưa đọc (CHỨC NĂNG 5, 6, 7)
 * 
 * Caregiver muốn biết: Có bao nhiêu cảnh báo chưa đọc?
 * Dùng để hiển thị badge trên app (ví dụ: "Alerts (5)" = 5 unread)
 * 
 * @param {number} caregiverId - ID của caregiver
 * 
 * @returns {Promise<number>}
 *          3 (caregiver#5 có 3 alerts chưa đọc)
 * 
 * API Endpoint:
 *   GET /api/alerts/caregiver/{caregiverId}/unread-count
 * 
 * Response Body:
 *   3
 * 
 * UI Usage:
 *   // Hiển thị badge "Alerts (3)"
 *   const unreadCount = await getUnreadCount(5);
 *   setAlertBadgeCount(unreadCount);
 * 
 * Example:
 *   // Check unread count mỗi lần load app
 *   const count = await getUnreadCount(caregiverId);
 *   if (count > 0) {
 *     console.log(`You have ${count} unread alerts`);
 *   }
 */
export const getUnreadCount = (caregiverId) =>
  api.get(`/alerts/caregiver/${caregiverId}/unread-count`);

/**
 * Đánh dấu cảnh báo đã đọc (CHỨC NĂNG 5, 6, 7)
 * 
 * Caregiver click vào cảnh báo → app gọi method này
 * Đánh dấu isRead=true → không hiển thị badge nữa
 * 
 * @param {number} id - ID của alert cần mark as read
 * 
 * @returns {Promise<any>}
 * 
 * API Endpoint:
 *   PUT /api/alerts/{id}/read
 * 
 * Flow:
 *   1. Caregiver app nhận click trên 1 alert
 *   2. App hiển thị alert detail
 *   3. App gọi markAsRead(alertId)
 *   4. Backend cập nhật DB: isRead = true
 *   5. Unread badge count giảm đi 1
 * 
 * Side Effects:
 *   - Đánh dấu alert là đã đọc
 *   - getUnreadCount() sẽ giảm đi 1
 * 
 * Example:
 *   // Caregiver xem chi tiết alert
 *   const alert = alerts[0];
 *   await markAsRead(alert.id);
 *   
 *   // Lấy lại unread count
 *   const newCount = await getUnreadCount(caregiverId); // giảm đi 1
 */
export const markAsRead = (id) => api.put(`/alerts/${id}/read`);
