import api from './client';

/**
 * prescriptions.js - API client cho quản lý đơn thuốc (Chức năng 1, 2)
 * 
 * Mục đích:
 *   - Chức năng 1: Quản lý đơn thuốc (CRUD)
 *   - Chức năng 2: Thiết lập lịch uống thuốc
 * 
 * Các API chính:
 *   - CRUD Prescription: getById, getByElderly, create, update, remove
 *   - CRUD Medication: addMedication, updateMedication, deleteMedication
 *   - CRUD Schedule: addSchedule, updateSchedule, deleteSchedule
 * 
 * Usage:
 *   import * as prescriptionAPI from '@/api/prescriptions';
 *   
 *   // Lấy đơn thuốc
 *   const prescription = await prescriptionAPI.getById(1);
 *   
 *   // Thêm thuốc
 *   await prescriptionAPI.addMedication(1, {
 *     name: 'Paracetamol',
 *     dosage: '500mg',
 *     unit: 'viên',
 *     quantity: 30,
 *     instructions: 'Uống sau ăn'
 *   });
 *   
 *   // Thiết lập lịch uống
 *   await prescriptionAPI.addSchedule(100, '08:00', 15);
 */

/**
 * Lấy đơn thuốc theo ID (CHỨC NĂNG 1)
 * 
 * @param {number} id - ID của prescription
 * 
 * @returns {Promise<Prescription>}
 *          {
 *            "id": 1,
 *            "elderly": {...},
 *            "medications": [
 *              {
 *                "id": 100,
 *                "name": "Paracetamol",
 *                "dosage": "500mg",
 *                "schedules": [...]
 *              }
 *            ],
 *            "createdBy": {...},
 *            "doctorNotes": "..."
 *          }
 * 
 * API Endpoint:
 *   GET /api/prescriptions/{id}
 * 
 * Example:
 *   const prescription = await getById(1);
 *   console.log(prescription.medications); // Hiển thị danh sách thuốc
 */
export const getById = (id) => api.get(`/prescriptions/${id}`);

/**
 * Lấy tất cả đơn thuốc của một elderly (CHỨC NĂNG 1)
 * 
 * Caregiver muốn xem: Elderly hiện đang dùng những thuốc nào?
 * 
 * @param {number} elderlyId - ID của elderly
 * 
 * @returns {Promise<Prescription[]>}
 *          [
 *            {
 *              "id": 5,
 *              "medications": [...],
 *              "createdAt": "2024-01-15 10:00:00"
 *            },
 *            {
 *              "id": 4,
 *              "medications": [...],
 *              "createdAt": "2024-01-14 15:30:00"
 *            }
 *          ]
 * 
 * API Endpoint:
 *   GET /api/prescriptions/elderly/{elderlyId}
 * 
 * Example:
 *   const prescriptions = await getByElderly(10);
 *   console.log(prescriptions.length); // Bao nhiêu đơn thuốc?
 */
export const getByElderly = (elderlyId) => api.get(`/prescriptions/elderly/${elderlyId}`);

/**
 * Tạo đơn thuốc mới (CHỨC NĂNG 1)
 * 
 * Bác sĩ tạo đơn thuốc cho elderly
 * Payload: Prescription object
 * 
 * @param {Object} prescription - Prescription object:
 *                {
 *                  "elderly": { "id": 10 },
 *                  "doctorNotes": "Uống thuốc huyết áp 2 lần/ngày"
 *                }
 * @param {number} createdBy - ID của người tạo (bác sĩ/caregiver)
 * 
 * @returns {Promise<Prescription>}
 *          {
 *            "id": 1,
 *            "elderly": {...},
 *            "createdBy": {...},
 *            "medications": [],
 *            "createdAt": "2024-01-15 10:00:00"
 *          }
 * 
 * API Endpoint:
 *   POST /api/prescriptions?createdBy={createdBy}
 *   Body: prescription object
 * 
 * Example:
 *   const newPrescription = await create({
 *     elderly: { id: 10 },
 *     doctorNotes: "Huyết áp cao"
 *   }, 5); // 5 = bác sĩ ID
 */
export const create = (prescription, createdBy) =>
  api.post(`/prescriptions?createdBy=${createdBy}`, prescription);

/**
 * Cập nhật đơn thuốc (CHỨC NĂNG 1)
 * 
 * Bác sĩ cập nhật thông tin đơn thuốc (ví dụ: ghi chú)
 * 
 * @param {number} id - ID của prescription
 * @param {Object} data - Fields cần update:
 *                {
 *                  "doctorNotes": "Ghi chú mới"
 *                }
 * 
 * @returns {Promise<Prescription>}
 * 
 * API Endpoint:
 *   PUT /api/prescriptions/{id}
 * 
 * Example:
 *   await update(1, { doctorNotes: "Thay đổi liều lượng" });
 */
export const update = (id, data) => api.put(`/prescriptions/${id}`, data);

/**
 * Xóa đơn thuốc (CHỨC NĂNG 1)
 * 
 * Xóa prescription + tất cả medications + schedules + histories
 * 
 * @param {number} id - ID của prescription
 * 
 * @returns {Promise<any>}
 * 
 * API Endpoint:
 *   DELETE /api/prescriptions/{id}
 * 
 * Warning:
 *   - Xóa prescription → xóa tất cả medications, schedules, histories
 *   - KHÔNG thể khôi phục
 * 
 * Example:
 *   await remove(1); // Xóa prescription #1
 */
export const remove = (id) => api.delete(`/prescriptions/${id}`);

/**
 * Thêm thuốc vào đơn (CHỨC NĂNG 1)
 * 
 * Sau khi tạo prescription, bác sĩ thêm các thuốc
 * 
 * @param {number} prescriptionId - ID của prescription
 * @param {Object} medication - Medication object:
 *                 {
 *                   "name": "Paracetamol",
 *                   "dosage": "500mg",
 *                   "unit": "viên",
 *                   "quantity": 30,
 *                   "instructions": "Uống sau ăn"
 *                 }
 * 
 * @returns {Promise<Medication>}
 *          {
 *            "id": 100,
 *            "prescriptionId": 1,
 *            "name": "Paracetamol",
 *            "dosage": "500mg",
 *            "unit": "viên",
 *            "quantity": 30,
 *            "schedules": []
 *          }
 * 
 * API Endpoint:
 *   POST /api/prescriptions/{prescriptionId}/medications
 * 
 * Example:
 *   const medication = await addMedication(1, {
 *     name: 'Paracetamol',
 *     dosage: '500mg',
 *     unit: 'viên',
 *     quantity: 30
 *   });
 *   console.log(medication.id); // 100 (medication ID)
 */
export const addMedication = (prescriptionId, medication) =>
  api.post(`/prescriptions/${prescriptionId}/medications`, medication);

/**
 * Thiết lập lịch uống thuốc (CHỨC NĂNG 2)
 * 
 * Sau khi thêm medication, thiết lập: Mấy giờ uống? Cách bao lâu nhắc?
 * 
 * @param {number} medicationId - ID của medication
 * @param {string} timeOfDay - Giờ uống (format: "HH:MM", ví dụ: "08:00")
 * @param {number} [reminderMinutesBefore=15] - Cách bao lâu trước giờ uống thì nhắc? (default: 15 phút)
 * 
 * @returns {Promise<MedicationSchedule>}
 *          {
 *            "id": 1000,
 *            "medicationId": 100,
 *            "timeOfDay": "08:00",
 *            "dayOfWeek": "ALL",
 *            "reminderMinutesBefore": 15,
 *            "isActive": true
 *          }
 * 
 * API Endpoint:
 *   POST /api/prescriptions/medications/{medicationId}/schedules
 * 
 * Reminder Timing:
 *   - MedicationReminderScheduler chạy mỗi phút
 *   - Nếu bây giờ = timeOfDay - reminderMinutesBefore → Gửi notification
 *   - Ví dụ: timeOfDay=08:00, reminderMinutes=15 → 07:45 nhắc
 * 
 * Example:
 *   const schedule = await addSchedule(100, '08:00', 15);
 *   // Elderly sẽ được nhắc lúc 07:45 (08:00 - 15 phút)
 */
export const addSchedule = (medicationId, timeOfDay, reminderMinutesBefore = 15) =>
  api.post(`/prescriptions/medications/${medicationId}/schedules`, {
    timeOfDay,
    reminderMinutesBefore,
  });

/**
 * Cập nhật thông tin thuốc (CHỨC NĂNG 1)
 * 
 * Thay đổi: tên thuốc, liều lượng, số lượng, v.v.
 * 
 * @param {number} medicationId - ID của medication
 * @param {Object} data - Fields cần update:
 *                {
 *                  "name": "Paracetamol (updated)",
 *                  "quantity": 60
 *                }
 * 
 * @returns {Promise<Medication>}
 * 
 * API Endpoint:
 *   PUT /api/prescriptions/medications/{medicationId}
 * 
 * Example:
 *   await updateMedication(100, { quantity: 60 });
 */
export const updateMedication = (medicationId, data) =>
  api.put(`/prescriptions/medications/${medicationId}`, data);

/**
 * Xóa thuốc khỏi đơn (CHỨC NĂNG 1)
 * 
 * Xóa medication + tất cả schedules + histories liên quan
 * 
 * @param {number} medicationId - ID của medication
 * 
 * @returns {Promise<any>}
 * 
 * API Endpoint:
 *   DELETE /api/prescriptions/medications/{medicationId}
 * 
 * Warning:
 *   - Xóa medication → xóa tất cả schedules và histories
 *   - KHÔNG thể khôi phục
 * 
 * Example:
 *   await deleteMedication(100); // Xóa medication #100
 */
export const deleteMedication = (medicationId) =>
  api.delete(`/prescriptions/medications/${medicationId}`);

/**
 * Cập nhật lịch uống thuốc (CHỨC NĂNG 2)
 * 
 * Thay đổi: Giờ uống, thời gian nhắc, có kích hoạt không
 * 
 * @param {number} scheduleId - ID của medication schedule
 * @param {Object} data - Fields cần update:
 *                {
 *                  "timeOfDay": "09:00",
 *                  "reminderMinutesBefore": 10,
 *                  "isActive": true
 *                }
 * 
 * @returns {Promise<MedicationSchedule>}
 * 
 * API Endpoint:
 *   PUT /api/prescriptions/schedules/{scheduleId}
 * 
 * Example:
 *   await updateSchedule(1000, {
 *     timeOfDay: '09:00',
 *     reminderMinutesBefore: 10
 *   });
 */
export const updateSchedule = (scheduleId, data) =>
  api.put(`/prescriptions/schedules/${scheduleId}`, data);

/**
 * Xóa lịch uống thuốc (CHỨC NĂNG 2)
 * 
 * Xóa schedule + tất cả medication histories
 * 
 * @param {number} scheduleId - ID của medication schedule
 * 
 * @returns {Promise<any>}
 * 
 * API Endpoint:
 *   DELETE /api/prescriptions/schedules/{scheduleId}
 * 
 * Alternative:
 *   - Thay vì xóa → updateSchedule(scheduleId, { isActive: false })
 *   - Disable schedule để giữ lịch sử
 * 
 * Example:
 *   await deleteSchedule(1000); // Xóa schedule #1000
 */
export const deleteSchedule = (scheduleId) =>
  api.delete(`/prescriptions/schedules/${scheduleId}`);
