import api from './client';

/**
 * medicationHistory.js - API client cho ghi nhận lịch sử uống thuốc (Chức năng 3, 4)
 * 
 * Mục đích:
 *   - Chức năng 3: Xác nhận đã uống thuốc (confirmTaken, skip)
 *   - Chức năng 4: Ghi nhận lịch sử uống thuốc (getByElderly)
 * 
 * Các API chính:
 *   - confirmTaken(): Elderly xác nhận đã uống
 *   - skip(): Elderly bỏ qua (skip) thuốc
 *   - getByElderly(): Caregiver xem lịch sử uống
 * 
 * Usage:
 *   import * as medHistoryAPI from '@/api/medicationHistory';
 *   
 *   // Xác nhận uống
 *   await medHistoryAPI.confirmTaken(100, new Date());
 *   
 *   // Bỏ qua
 *   await medHistoryAPI.skip(100, new Date(), "Bị buồn nôn");
 *   
 *   // Xem lịch sử
 *   const history = await medHistoryAPI.getByElderly(10, startDate, endDate);
 */

/**
 * Xác nhận đã uống thuốc (CHỨC NĂNG 3)
 * 
 * Elderly xác nhận: "Tôi đã uống thuốc vào lúc này"
 * Status: PENDING → TAKEN
 * 
 * @param {number} scheduleId - ID của medication schedule
 * @param {Date|string} scheduledTime - Giờ uống lập kế hoạch (ví dụ: "2024-01-15 08:00:00")
 *                                      Có thể là Date object hoặc ISO string
 * 
 * @returns {Promise<MedicationHistory>}
 *          {
 *            "id": 1000,
 *            "scheduleId": 100,
 *            "scheduledTime": "2024-01-15T08:00:00",
 *            "status": "TAKEN",
 *            "takenAt": "2024-01-15T08:05:30",
 *            "notes": null
 *          }
 * 
 * API Endpoint:
 *   POST /api/medication-history/confirm
 *   Body: {
 *     "scheduleId": 100,
 *     "scheduledTime": "2024-01-15T08:00:00"
 *   }
 * 
 * Side Effects:
 *   - Tạo/update medication_history record
 *   - Gửi WebSocket realtime → elderly & caregivers
 *   - Caregiver xem: "Elderly vừa xác nhận uống lúc 08:05"
 * 
 * Example:
 *   // Elderly bấm "Xác nhận đã uống"
 *   await confirmTaken(100, new Date());
 *   // Caregiver thấy realtime update: "Đã uống"
 */
export const confirmTaken = (scheduleId, scheduledTime) =>
  api.post('/medication-history/confirm', {
    scheduleId,
    scheduledTime: typeof scheduledTime === 'string' ? scheduledTime : scheduledTime?.toISOString?.(),
  });

/**
 * Bỏ qua (Skip) thuốc (CHỨC NĂNG 3)
 * 
 * Elderly bỏ qua: "Tôi không muốn uống thuốc lần này"
 * Có thể ghi chú lý do
 * Status: PENDING → SKIPPED
 * 
 * @param {number} scheduleId - ID của medication schedule
 * @param {Date|string} scheduledTime - Giờ uống lập kế hoạch
 * @param {string|null} [notes=null] - Ghi chú lý do bỏ qua (optional)
 *                                     Ví dụ: "Bị buồn nôn", "Quên", etc.
 * 
 * @returns {Promise<MedicationHistory>}
 *          {
 *            "id": 1001,
 *            "scheduleId": 100,
 *            "scheduledTime": "2024-01-15T12:00:00",
 *            "status": "SKIPPED",
 *            "takenAt": "2024-01-15T12:02:00",
 *            "notes": "Bị buồn nôn"
 *          }
 * 
 * API Endpoint:
 *   POST /api/medication-history/skip
 *   Body: {
 *     "scheduleId": 100,
 *     "scheduledTime": "2024-01-15T12:00:00",
 *     "notes": "Bị buồn nôn"
 *   }
 * 
 * Side Effects:
 *   - Tạo/update medication_history record
 *   - Gửi WebSocket realtime → elderly & caregivers
 *   - Caregiver xem: "Elderly bỏ qua (bị buồn nôn)"
 * 
 * Example:
 *   // Elderly bấm "Bỏ qua"
 *   await skip(100, new Date(), "Bị buồn nôn");
 *   // Caregiver thấy realtime: "Bỏ qua - Bị buồn nôn"
 */
export const skip = (scheduleId, scheduledTime, notes = null) =>
  api.post('/medication-history/skip', {
    scheduleId,
    scheduledTime: typeof scheduledTime === 'string' ? scheduledTime : scheduledTime?.toISOString?.(),
    notes,
  });

/**
 * Utility: Chuyển Date thành ISO format (local time, không UTC)
 * 
 * Dùng để gửi date-time query parameter (format: "2024-01-15T14:30:45")
 * 
 * @param {Date|string|null} d - Date object hoặc date string
 * 
 * @returns {string|null} ISO format "YYYY-MM-DDTHH:MM:SS", hoặc null nếu input null
 * 
 * Example:
 *   toISOLocal(new Date(2024, 0, 15, 14, 30))
 *   // Trả về: "2024-01-15T14:30:00"
 */
function toISOLocal(d) {
  // Null check
  if (!d) return null;
  // Convert to Date object nếu cần
  const x = d instanceof Date ? d : new Date(d);
  // Pad numbers: 1 → "01", 10 → "10"
  const pad = (n) => String(n).padStart(2, '0');
  // Format: "YYYY-MM-DDTHH:MM:SS"
  return `${x.getFullYear()}-${pad(x.getMonth() + 1)}-${pad(x.getDate())}T${pad(x.getHours())}:${pad(x.getMinutes())}:${pad(x.getSeconds())}`;
}

/**
 * Lấy lịch sử uống thuốc của elderly trong khoảng thời gian (CHỨC NĂNG 4)
 * 
 * Caregiver xem: Elderly uống thuốc như thế nào trong 1 tuần/tháng?
 * Phát hiện pattern: Ngày nào elderly hay bỏ qua thuốc?
 * 
 * @param {number} elderlyId - ID của elderly
 * @param {Date|string|null} start - Ngày bắt đầu (ví dụ: new Date("2024-01-01"))
 *                                   Nếu null → không filter by start date
 * @param {Date|string|null} end - Ngày kết thúc (ví dụ: new Date("2024-01-31"))
 *                                 Nếu null → không filter by end date
 * 
 * @returns {Promise<MedicationHistory[]>}
 *          [
 *            {
 *              "id": 1,
 *              "medicationName": "Paracetamol",
 *              "scheduledTime": "2024-01-15T08:00:00",
 *              "status": "TAKEN",
 *              "takenAt": "2024-01-15T08:05:00",
 *              "notes": null
 *            },
 *            {
 *              "id": 2,
 *              "medicationName": "Hypertension med",
 *              "scheduledTime": "2024-01-15T12:00:00",
 *              "status": "MISSED",
 *              "takenAt": null,
 *              "notes": null
 *            }
 *          ]
 * 
 * API Endpoint:
 *   GET /api/medication-history/elderly/{elderlyId}?start={start}&end={end}
 * 
 * Query Parameters:
 *   - start: Start date (ISO format: "2024-01-01T00:00:00")
 *   - end: End date (ISO format: "2024-01-31T23:59:59")
 * 
 * Use Cases:
 *   - Caregiver generate report: "Lịch sử uống thuốc tháng 1"
 *   - Phát hiện: "Tuần này, elderly bỏ lỡ 3 lần"
 *   - Monitor compliance: Elderly có tuân thủ lịch uống không?
 * 
 * Date Range Examples:
 *   - Day: start = 2024-01-15, end = 2024-01-15 (cùng ngày)
 *   - Week: start = 2024-01-08, end = 2024-01-14
 *   - Month: start = 2024-01-01, end = 2024-01-31
 * 
 * Example:
 *   // Xem lịch sử tháng 1
 *   const history = await getByElderly(10, new Date(2024, 0, 1), new Date(2024, 0, 31));
 *   
 *   // Hiển thị chart/graph
 *   history.forEach(h => {
 *     console.log(`${h.medicationName}: ${h.status} lúc ${h.scheduledTime}`);
 *   });
 */
export const getByElderly = (elderlyId, start, end) =>
  api.get(`/medication-history/elderly/${elderlyId}`, {
    params: { start: toISOLocal(start), end: toISOLocal(end) },
  });
