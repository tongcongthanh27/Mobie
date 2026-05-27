import api from './client';

/**
 * checkIns.js - API client cho check-in hằng ngày (Chức năng 7)
 * 
 * Mục đích:
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 *   - Theo dõi: Elderly có sử dụng app hằng ngày không? (Activity tracking)
 *   - Phát hiện: Nếu elderly không check-in cả ngày → DailyCheckinAlertScheduler gửi cảnh báo
 * 
 * Check-in Types:
 *   - ACTIVE: Elderly chủ động bấm check-in ("Tôi khỏe")
 *   - PASSIVE: Hệ thống tự động ghi nhận (ví dụ: khi elderly mở app)
 * 
 * Các API chính:
 *   - create(): Tạo check-in (ACTIVE hoặc PASSIVE)
 *   - getByElderly(): Lấy lịch sử check-in
 * 
 * Usage:
 *   import * as checkInAPI from '@/api/checkIns';
 *   
 *   // Elderly bấm check-in
 *   await checkInAPI.create(10, 'ACTIVE', 'Feeling good', 10.7769, 106.7009);
 *   
 *   // Caregiver xem lịch sử
 *   const history = await checkInAPI.getByElderly(10, 30);
 */

/**
 * Tạo check-in (CHỨC NĂNG 7)
 * 
 * Elderly check-in → Ghi nhận: "Elderly vẫn bình thường, đang sử dụng app"
 * Mỗi ngày chỉ có thể ACTIVE check-in 1 lần
 * 
 * @param {number} elderlyId - ID của elderly check-in
 * @param {string} type - Check-in type: "ACTIVE" (user-initiated) hoặc "PASSIVE" (system auto-recorded)
 * @param {string} [notes] - Ghi chú (optional, ví dụ: "Feeling good")
 * @param {number} [latitude] - GPS latitude (optional)
 * @param {number} [longitude] - GPS longitude (optional)
 * 
 * @returns {Promise<CheckIn>}
 *          {
 *            "id": 1,
 *            "elderlyId": 10,
 *            "type": "ACTIVE",
 *            "notes": "Feeling good",
 *            "latitude": 10.7769,
 *            "longitude": 106.7009,
 *            "checkedAt": "2024-01-15 10:30:00"
 *          }
 * 
 * API Endpoint:
 *   POST /api/check-ins
 *   Body: {
 *     "elderlyId": 10,
 *     "type": "ACTIVE",
 *     "notes": "Feeling good",
 *     "latitude": 10.7769,
 *     "longitude": 106.7009
 *   }
 * 
 * Daily Limit:
 *   - ACTIVE check-in: 1 lần/ngày (mỗi ngày chỉ check-in 1 lần)
 *     * Lần đầu hôm nay → Success
 *     * Lần 2+ hôm nay → Error: "Bạn đã điểm danh hôm nay rồi"
 *   
 *   - PASSIVE check-in: Không giới hạn (hệ thống ghi nhận nhiều lần)
 * 
 * Check-in Types Explained:
 *   - ACTIVE: Elderly chủ động bấm "Check-in" button
 *     * Dùng để verify: Elderly vẫn bình thường, có thể dùng app
 *   
 *   - PASSIVE: Hệ thống tự động ghi nhận
 *     * Ví dụ: Khi elderly mở app, có heart rate sensor data, movement, etc.
 *     * Dùng để track engagement: Elderly có sử dụng app không?
 * 
 * Side Effects:
 *   - Tạo check_in record
 *   - Update elderly_profile: lastCheckinAt, lastActiveAt, location
 *   - WebSocket broadcast: elderly & caregivers nhận realtime update
 * 
 * Error Handling:
 *   - Nếu elderly không tồn tại → Error 404
 *   - Nếu ACTIVE check-in đã tồn tại hôm nay → Error 400 "Bạn đã điểm danh hôm nay rồi"
 * 
 * Flow:
 *   1. Elderly app: Lấy current location (GPS)
 *   2. Elderly bấm "Check-in" button
 *   3. App gọi create(elderlyId, 'ACTIVE', notes, lat, lng)
 *   4. Backend validate + tạo check-in
 *   5. Backend update elderly profile (lastCheckinAt, location)
 *   6. Backend broadcast WebSocket
 *   7. Caregiver xem realtime: "Elderly vừa check-in lúc 10:30"
 * 
 * Example:
 *   // Elderly bấm "Check-in"
 *   try {
 *     const checkIn = await create(
 *       10,              // elderlyId
 *       'ACTIVE',        // type
 *       'Feeling good',  // notes
 *       10.7769,         // latitude
 *       106.7009         // longitude
 *     );
 *     console.log("Checked in successfully:", checkIn.id);
 *   } catch (error) {
 *     if (error.response?.status === 400) {
 *       console.warn("Already checked in today");
 *     } else {
 *       console.error("Failed to check in:", error);
 *     }
 *   }
 */
export const create = (elderlyId, type, notes, latitude, longitude) =>
  api.post('/check-ins', { elderlyId, type, notes, latitude, longitude });

/**
 * Lấy lịch sử check-in của elderly (CHỨC NĂNG 7)
 * 
 * Caregiver xem: Elderly check-in vào những ngày nào? Có pattern gì?
 * Phát hiện: "Elderly bỏ lỡ check-in 3 ngày liên tiếp" → Có vấn đề gì không?
 * 
 * @param {number} elderlyId - ID của elderly
 * @param {number} [limit=30] - Số lượng check-in tối đa (default: 30 = ~30 ngày)
 * 
 * @returns {Promise<CheckIn[]>}
 *          [
 *            {
 *              "id": 1,
 *              "type": "ACTIVE",
 *              "notes": "Feeling good",
 *              "checkedAt": "2024-01-15 10:30:00"
 *            },
 *            {
 *              "id": 2,
 *              "type": "PASSIVE",
 *              "notes": null,
 *              "checkedAt": "2024-01-14 09:15:00"
 *            },
 *            {
 *              "id": 3,
 *              "type": "ACTIVE",
 *              "notes": "Bình thường",
 *              "checkedAt": "2024-01-13 11:00:00"
 *            }
 *          ]
 * 
 * API Endpoint:
 *   GET /api/check-ins/elderly/{elderlyId}?limit={limit}
 * 
 * Pagination:
 *   - First call: getByElderly(10, 30) → 30 newest check-ins (~30 days)
 *   - Next page: getByElderly(10, 60) → 60 newest check-ins (load more)
 * 
 * Use Cases:
 *   - Caregiver generate report: "Lịch sử check-in 1 tháng"
 *   - Detect pattern: Ngày nào elderly hay bỏ check-in?
 *   - Monitor engagement: Elderly có sử dụng app hằng ngày không?
 *   - Alert trigger: Nếu 2-3 ngày không check-in → DailyCheckinAlertScheduler gửi cảnh báo
 * 
 * Example:
 *   // Caregiver xem 30 check-in gần nhất
 *   const checkIns = await getByElderly(10, 30);
 *   
 *   // Hiển thị lịch sử
 *   checkIns.forEach(ci => {
 *     console.log(`${ci.checkedAt}: ${ci.type} (${ci.notes || 'no notes'})`);
 *   });
 *   
 *   // Phát hiện: Ngày nào không check-in?
 *   const daysWithoutCheckin = [];
 *   for (let i = 0; i < 30; i++) {
 *     const date = new Date();
 *     date.setDate(date.getDate() - i);
 *     const hasCheckIn = checkIns.some(ci => ci.checkedAt.startsWith(date.toISOString().split('T')[0]));
 *     if (!hasCheckIn) daysWithoutCheckin.push(date);
 *   }
 *   console.log("Days without check-in:", daysWithoutCheckin);
 */
export const getByElderly = (elderlyId, limit = 30) =>
  api.get(`/check-ins/elderly/${elderlyId}?limit=${limit}`);
