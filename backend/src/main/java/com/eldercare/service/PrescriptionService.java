package com.eldercare.service;

import com.eldercare.model.*;
import com.eldercare.repository.MedicationRepository;
import com.eldercare.repository.MedicationScheduleRepository;
import com.eldercare.repository.PrescriptionRepository;
import com.eldercare.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.List;

/**
 * PrescriptionService - Business logic cho quản lý đơn thuốc (Chức năng 1, 2)
 * 
 * Mục đích:
 *   - Chức năng 1: Quản lý đơn thuốc (CRUD)
 *   - Chức năng 2: Thiết lập lịch uống thuốc
 * 
 * Các phương thức chính:
 *   1. CRUD Prescription: create(), update(), delete(), findById(), findByElderlyId()
 *   2. Medication CRUD: addMedication(), updateMedication(), deleteMedication()
 *   3. Schedule CRUD: addSchedule(), updateSchedule(), deleteSchedule()
 * 
 * Database Schema:
 *   - prescriptions: id, elderly_id, doctor_notes, created_by_id, created_at, updated_at
 *   - medications: id, prescription_id, name, dosage, unit, quantity, instructions
 *   - medication_schedules: id, medication_id, time_of_day, day_of_week, reminder_minutes_before, is_active
 * 
 * Cascade Delete:
 *   - Xóa prescription → xóa tất cả medications → xóa tất cả schedules → xóa tất cả histories
 *   - Xóa medication → xóa tất cả schedules → xóa tất cả histories
 *   - Xóa schedule → xóa tất cả histories liên quan
 * 
 * Transaction Scope:
 *   - Các method được mark @Transactional để đảm bảo atomicity
 *   - Nếu error xảy ra giữa chừng → Rollback tất cả changes
 * 
 * Dependencies:
 *   - PrescriptionRepository: Query/Save prescriptions
 *   - MedicationRepository: Query/Save medications
 *   - MedicationScheduleRepository: Query/Save medication schedules
 *   - UserRepository: Lấy thông tin người tạo (doctor/caregiver)
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class PrescriptionService {

    // Repository để truy vấn & lưu prescription
    private final PrescriptionRepository prescriptionRepository;
    // Repository để truy vấn & lưu medication
    private final MedicationRepository medicationRepository;
    // Repository để truy vấn & lưu medication schedule
    private final MedicationScheduleRepository scheduleRepository;
    // Repository để lấy thông tin user (doctor/caregiver)
    private final UserRepository userRepository;

    /**
     * Tạo đơn thuốc mới (CHỨC NĂNG 1)
     * 
     * Bác sĩ tạo một đơn thuốc cho người cao tuổi
     * Đơn thuốc chứa: ghi chú từ bác sĩ, người tạo (bác sĩ), thời gian tạo
     * 
     * @param prescription - Đối tượng Prescription:
     *                      {
     *                        "elderly": User(id=10, name="Nguyễn Văn A"),
     *                        "doctorNotes": "Uống thuốc huyết áp 2 lần/ngày"
     *                      }
     * @param createdById - ID của người tạo (bác sĩ hoặc caregiver)
     * 
     * @return Prescription object được lưu vào DB với:
     *         - id: auto-generated
     *         - createdBy: User (bác sĩ)
     *         - createdAt: current timestamp
     *         - medications: rỗng (sẽ thêm sau qua addMedication())
     * 
     * Database:
     *   INSERT INTO prescriptions (elderly_id, doctor_notes, created_by_id, created_at, updated_at)
     *   VALUES (?, ?, ?, NOW(), NOW())
     * 
     * Side Effects:
     *   - Tạo record Prescription trong DB
     *   - Ghi nhận: Người nào tạo đơn thuốc (createdBy)
     * 
     * Example:
     *   Prescription prescription = new Prescription();
     *   prescription.setElderly(elderly);
     *   prescription.setDoctorNotes("Huyết áp cao");
     *   prescriptionService.create(prescription, 5); // 5 = doctor ID
     * 
     * @see #addMedication(Long, Medication) - Thêm thuốc vào đơn
     * @see #addSchedule(Long, LocalTime, Integer) - Thêm lịch uống
     */
    public Prescription create(Prescription prescription, Long createdById) {
        // Lấy user (bác sĩ/caregiver) từ DB
        User creator = userRepository.findById(createdById).orElse(null);
        // Ghi nhận người tạo
        prescription.setCreatedBy(creator);
        // Lưu prescription vào DB
        return prescriptionRepository.save(prescription);
    }

    /**
     * Cập nhật đơn thuốc (CHỨC NĂNG 1)
     * 
     * Bác sĩ hoặc caregiver cập nhật thông tin đơn thuốc
     * Ví dụ: Thay đổi ghi chú từ bác sĩ
     * 
     * @param prescription - Đối tượng Prescription với các field cập nhật:
     *                      {
     *                        "id": 1,
     *                        "doctorNotes": "Ghi chú mới"
     *                      }
     * 
     * @return Prescription object sau khi cập nhật
     * 
     * Database:
     *   UPDATE prescriptions
     *   SET doctor_notes = ?, updated_at = NOW()
     *   WHERE id = ?
     * 
     * Flow:
     *   1. Client gửi Prescription object với id + fields cần update
     *   2. Service gọi prescriptionRepository.save() → update DB
     *   3. updated_at tự động cập nhật bởi @UpdateTimestamp annotation
     * 
     * Note:
     *   - Để thay đổi medications → Dùng updateMedication()
     *   - Để thay đổi schedules → Dùng updateSchedule()
     * 
     * @see #updateMedication(Long, Medication) - Cập nhật thuốc
     * @see #updateSchedule(Long, LocalTime, Integer, Boolean) - Cập nhật lịch
     */
    public Prescription update(Prescription prescription) {
        // Lưu prescription vào DB (nếu id tồn tại → update, ngược lại → insert)
        return prescriptionRepository.save(prescription);
    }

    /**
     * Xóa đơn thuốc (CHỨC NĂNG 1)
     * 
     * Xóa một đơn thuốc + tất cả medications + tất cả schedules liên quan
     * Cascade delete: Xóa parent → xóa tất cả children
     * 
     * @param id - ID của prescription cần xóa
     * 
     * Database Cascade:
     *   Step 1: Xóa tất cả medication_history entries
     *   Step 2: Xóa tất cả medication_schedules
     *   Step 3: Xóa tất cả medications
     *   Step 4: Xóa prescription
     * 
     *   DELETE FROM medication_history WHERE schedule_id IN (
     *     SELECT id FROM medication_schedules WHERE medication_id IN (
     *       SELECT id FROM medications WHERE prescription_id = ?
     *     )
     *   )
     *   DELETE FROM medication_schedules WHERE medication_id IN (...)
     *   DELETE FROM medications WHERE prescription_id = ?
     *   DELETE FROM prescriptions WHERE id = ?
     * 
     * Side Effects:
     *   - Xóa tất cả records liên quan
     *   - Elderly mất toàn bộ thông tin về đơn thuốc + lịch + lịch sử uống
     *   - KHÔNG thể khôi phục được
     * 
     * Warning:
     *   - Hãy cẩn thận trước khi xóa
     *   - Có thể implement soft delete (thêm deleted_at) để giữ lịch sử
     * 
     * @see #deleteMedication(Long) - Xóa 1 thuốc
     * @see #deleteSchedule(Long) - Xóa 1 lịch uống
     */
    public void delete(Long id) {
        // Xóa prescription từ DB (cascade delete xảy ra tự động)
        prescriptionRepository.deleteById(id);
    }

    /**
     * Tìm đơn thuốc theo ID (CHỨC NĂNG 1)
     * 
     * @param id - ID của prescription
     * 
     * @return Prescription object:
     *         {
     *           "id": 1,
     *           "elderly": {...},
     *           "medications": [
     *             {
     *               "id": 1,
     *               "name": "Thuốc huyết áp",
     *               "dosage": "10mg",
     *               "schedules": [...]
     *             }
     *           ],
     *           "createdBy": {...},
     *           "doctorNotes": "..."
     *         }
     * 
     * @throws RuntimeException nếu prescription không tồn tại
     * 
     * Database:
     *   SELECT * FROM prescriptions WHERE id = ?
     * 
     * Example:
     *   Prescription prescription = prescriptionService.findById(1);
     *   // Lấy toàn bộ medications + schedules lên (eager fetch)
     * 
     * @see #findByElderlyId(Long) - Lấy tất cả đơn của 1 elderly
     */
    public Prescription findById(Long id) {
        // Tìm prescription trong DB, nếu không tồn tại → throw exception
        return prescriptionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy đơn thuốc"));
    }

    /**
     * Lấy tất cả đơn thuốc của một người cao tuổi (CHỨC NĂNG 1)
     * 
     * Lấy danh sách tất cả đơn thuốc hiện tại của 1 elderly
     * Kết quả được sắp xếp theo thời gian tạo (mới nhất trước)
     * 
     * @param elderlyId - ID của người cao tuổi
     * 
     * @return List<Prescription>:
     *         [
     *           {
     *             "id": 5,
     *             "doctorNotes": "Tạo hôm nay",
     *             "medications": [...],
     *             "createdAt": "2024-01-15 10:00:00"
     *           },
     *           {
     *             "id": 4,
     *             "doctorNotes": "Tạo hôm qua",
     *             "medications": [...],
     *             "createdAt": "2024-01-14 15:30:00"
     *           }
     *         ]
     * 
     * @throws RuntimeException nếu elderly không tồn tại
     * 
     * Database:
     *   SELECT * FROM prescriptions
     *   WHERE elderly_id = ?
     *   ORDER BY created_at DESC
     * 
     * Use Case:
     *   - Caregiver xem lịch sử tất cả đơn thuốc của elderly
     *   - Biết elderly đang dùng những thuốc nào
     * 
     * @see #findById(Long) - Lấy 1 đơn cụ thể
     */
    public List<Prescription> findByElderlyId(Long elderlyId) {
        // Lấy elderly từ DB, nếu không tồn tại → throw exception
        User elderly = userRepository.findById(elderlyId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy người cao tuổi"));
        // Query tất cả prescriptions, sắp xếp mới nhất trước
        return prescriptionRepository.findByElderlyOrderByCreatedAtDesc(elderly);
    }

    /**
     * Thêm thuốc vào đơn thuốc (CHỨC NĂNG 1)
     * 
     * Sau khi tạo prescription, bác sĩ thêm các thuốc vào đơn
     * Mỗi thuốc có: tên, liều lượng, đơn vị, số lượng, hướng dẫn
     * 
     * @param prescriptionId - ID của prescription muốn thêm thuốc
     * @param medication - Medication object:
     *                    {
     *                      "name": "Paracetamol",
     *                      "dosage": "500mg",
     *                      "unit": "viên",
     *                      "quantity": 30,
     *                      "instructions": "Uống sau ăn"
     *                    }
     * 
     * @return Medication object được lưu vào DB:
     *         {
     *           "id": 100,
     *           "prescriptionId": 1,
     *           "name": "Paracetamol",
     *           "dosage": "500mg",
     *           "schedules": [] (rỗng, sẽ thêm via addSchedule())
     *         }
     * 
     * @throws RuntimeException nếu prescription không tồn tại
     * 
     * Database:
     *   INSERT INTO medications (prescription_id, name, dosage, unit, quantity, instructions)
     *   VALUES (?, ?, ?, ?, ?, ?)
     * 
     * Transactional:
     *   - Nếu error xảy ra → Rollback insert
     *   - Đảm bảo atomicity
     * 
     * Flow:
     *   1. Tìm prescription (throw error nếu không tồn tại)
     *   2. Set medication.prescription = prescription
     *   3. Lưu medication vào DB
     *   4. Return medication (có id mới)
     * 
     * Next Step:
     *   - Sau khi add medication, gọi addSchedule() để thêm lịch uống
     * 
     * @see #addSchedule(Long, LocalTime, Integer) - Thêm lịch uống thuốc
     * @see #updateMedication(Long, Medication) - Cập nhật thuốc
     * @see #deleteMedication(Long) - Xóa thuốc
     */
    @Transactional
    public Medication addMedication(Long prescriptionId, Medication medication) {
        // Lấy prescription từ DB (findById sẽ throw error nếu không tồn tại)
        Prescription prescription = findById(prescriptionId);
        // Liên kết medication với prescription
        medication.setPrescription(prescription);
        // Lưu medication vào DB
        return medicationRepository.save(medication);
    }

    /**
     * Thêm lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * Sau khi thêm medication, bác sĩ thiết lập: Mấy giờ uống? Cách bao lâu nhắc nhở?
     * 1 thuốc có thể có nhiều lịch (ví dụ: Paracetamol lúc 8h, 12h, 18h)
     * 
     * @param medicationId - ID của medication (cần thêm lịch)
     * @param timeOfDay - Giờ uống: ví dụ LocalTime.of(8, 0) = 08:00
     * @param reminderMinutes - Cách bao lâu trước giờ uống thì nhắc? (default: 15 phút)
     * 
     * @return MedicationSchedule object:
     *         {
     *           "id": 1000,
     *           "medicationId": 100,
     *           "timeOfDay": "08:00",
     *           "dayOfWeek": "ALL",
     *           "reminderMinutesBefore": 15,
     *           "isActive": true
     *         }
     * 
     * @throws RuntimeException nếu medication không tồn tại
     * 
     * Database:
     *   INSERT INTO medication_schedules (medication_id, time_of_day, day_of_week, reminder_minutes_before, is_active)
     *   VALUES (?, ?, 'ALL', ?, true)
     * 
     * Transactional:
     *   - Đảm bảo atomicity: Nếu error → rollback
     * 
     * Default Values:
     *   - dayOfWeek = "ALL" → Mỗi ngày uống (không có ngày không uống)
     *   - reminderMinutes = 15 nếu NULL → 15 phút trước giờ uống sẽ nhắc
     *   - isActive = true → Schedule này được kích hoạt
     * 
     * Flow:
     *   1. Lấy medication từ DB (throw error nếu không tồn tại)
     *   2. Tạo MedicationSchedule object
     *   3. Set default values (dayOfWeek="ALL", isActive=true)
     *   4. Lưu vào DB
     *   5. MedicationReminderScheduler sẽ dùng này để gửi notification
     * 
     * Push Notification Timing:
     *   - MedicationReminderScheduler chạy mỗi phút
     *   - Nếu bây giờ = timeOfDay - reminderMinutesBefore → Gửi notification
     *   - Ví dụ: timeOfDay=08:00, reminderMinutes=15 → 07:45 gửi "Uống thuốc lúc 8h"
     * 
     * Example:
     *   prescriptionService.addSchedule(100, LocalTime.of(8, 0), 15);
     *   // Lúc 07:45 hôm nay → app nhắc: "Hãy chuẩn bị uống Paracetamol lúc 8h"
     * 
     * @see #updateSchedule(Long, LocalTime, Integer, Boolean) - Cập nhật lịch
     * @see #deleteSchedule(Long) - Xóa lịch
     * @see MedicationReminderScheduler - Scheduler gửi notification
     */
    @Transactional
    public MedicationSchedule addSchedule(Long medicationId, LocalTime timeOfDay, Integer reminderMinutes) {
        // Lấy medication từ DB (throw error nếu không tồn tại)
        Medication medication = medicationRepository.findById(medicationId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy thuốc"));
        // Tạo MedicationSchedule object
        MedicationSchedule schedule = MedicationSchedule.builder()
                .medication(medication)
                .timeOfDay(timeOfDay)
                // Mặc định: mỗi ngày uống (không có ngày không uống)
                .dayOfWeek("ALL")
                // Nếu reminderMinutes = null → default 15 phút
                .reminderMinutesBefore(reminderMinutes != null ? reminderMinutes : 15)
                // Kích hoạt schedule này
                .isActive(true)
                .build();
        // Lưu schedule vào DB
        return scheduleRepository.save(schedule);
    }

    /**
     * Cập nhật thông tin thuốc (CHỨC NĂNG 1)
     * 
     * Bác sĩ hoặc caregiver cập nhật: tên thuốc, liều lượng, số lượng, v.v.
     * 
     * @param medicationId - ID của medication cần cập nhật
     * @param updates - Medication object với các field cần cập nhật:
     *                 {
     *                   "name": "Paracetamol (updated)",
     *                   "dosage": "500mg",
     *                   "quantity": 30
     *                 }
     * 
     * @return Medication object sau khi cập nhật
     * 
     * Database:
     *   UPDATE medications
     *   SET name = ?, dosage = ?, unit = ?, quantity = ?, instructions = ?
     *   WHERE id = ?
     * 
     * Transactional:
     *   - Đảm bảo atomicity: Nếu error → rollback
     * 
     * Null-safe Update:
     *   - Chỉ cập nhật field nào được cung cấp (khác NULL)
     *   - Field NULL thì không thay đổi
     *   - Ví dụ: Nếu chỉ gửi "name" → chỉ cập nhật name, dosage/quantity giữ nguyên
     * 
     * Flow:
     *   1. Lấy medication hiện tại từ DB (throw error nếu không tồn tại)
     *   2. Cập nhật các field (nếu value != NULL)
     *   3. Lưu vào DB
     * 
     * Example:
     *   Medication updates = new Medication();
     *   updates.setName("Paracetamol 1000mg");
     *   prescriptionService.updateMedication(100, updates);
     * 
     * @see #addMedication(Long, Medication) - Thêm thuốc mới
     * @see #deleteMedication(Long) - Xóa thuốc
     */
    @Transactional
    public Medication updateMedication(Long medicationId, Medication updates) {
        // Lấy medication hiện tại từ DB (throw error nếu không tồn tại)
        Medication m = medicationRepository.findById(medicationId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy thuốc"));
        // Cập nhật name (nếu được cung cấp)
        if (updates.getName() != null) m.setName(updates.getName());
        // Cập nhật dosage (nếu được cung cấp)
        if (updates.getDosage() != null) m.setDosage(updates.getDosage());
        // Cập nhật unit (nếu được cung cấp)
        if (updates.getUnit() != null) m.setUnit(updates.getUnit());
        // Cập nhật quantity (nếu được cung cấp)
        if (updates.getQuantity() != null) m.setQuantity(updates.getQuantity());
        // Cập nhật instructions (nếu được cung cấp)
        if (updates.getInstructions() != null) m.setInstructions(updates.getInstructions());
        // Lưu vào DB
        return medicationRepository.save(m);
    }

    /**
     * Xóa thuốc khỏi đơn (CHỨC NĂNG 1)
     * 
     * Xóa 1 thuốc + tất cả lịch uống + tất cả lịch sử uống của thuốc đó
     * Cascade delete: Xóa medication → xóa tất cả schedules → xóa tất cả histories
     * 
     * @param medicationId - ID của medication cần xóa
     * 
     * Database Cascade:
     *   DELETE FROM medication_history WHERE schedule_id IN (
     *     SELECT id FROM medication_schedules WHERE medication_id = ?
     *   )
     *   DELETE FROM medication_schedules WHERE medication_id = ?
     *   DELETE FROM medications WHERE id = ?
     * 
     * Transactional:
     *   - Đảm bảo atomicity: Nếu error → rollback tất cả
     * 
     * Side Effects:
     *   - Xóa tất cả schedules liên quan
     *   - Xóa tất cả medication_history entries
     *   - KHÔNG thể khôi phục
     * 
     * @see #deleteSchedule(Long) - Xóa 1 schedule
     * @see #delete(Long) - Xóa toàn bộ prescription
     */
    @Transactional
    public void deleteMedication(Long medicationId) {
        // Xóa medication từ DB (cascade delete xảy ra tự động)
        medicationRepository.deleteById(medicationId);
    }

    /**
     * Cập nhật lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * Caregiver hoặc bác sĩ cập nhật: Mấy giờ uống? Cách bao lâu nhắc? Có kích hoạt không?
     * 
     * @param scheduleId - ID của medication schedule cần cập nhật
     * @param timeOfDay - Giờ uống mới (ví dụ: 09:00) [optional]
     * @param reminderMinutesBefore - Cách bao lâu nhắc trước (ví dụ: 15 phút) [optional]
     * @param isActive - Có kích hoạt schedule này không? true/false [optional]
     * 
     * @return MedicationSchedule object sau khi cập nhật:
     *         {
     *           "id": 1000,
     *           "timeOfDay": "09:00",
     *           "reminderMinutesBefore": 10,
     *           "isActive": true
     *         }
     * 
     * @throws RuntimeException nếu schedule không tồn tại
     * 
     * Database:
     *   UPDATE medication_schedules
     *   SET time_of_day = ?, reminder_minutes_before = ?, is_active = ?
     *   WHERE id = ?
     * 
     * Transactional:
     *   - Đảm bảo atomicity
     * 
     * Null-safe Update:
     *   - Chỉ cập nhật field nào được cung cấp (khác NULL)
     *   - Field NULL → giữ nguyên giá trị cũ
     * 
     * Disable Schedule:
     *   - Nếu isActive = false → MedicationReminderScheduler sẽ bỏ qua schedule này
     *   - Elderly sẽ KHÔNG nhận notification cho schedule này
     *   - Dữ liệu vẫn giữ (soft disable, không xóa)
     * 
     * Flow:
     *   1. Lấy schedule từ DB (throw error nếu không tồn tại)
     *   2. Cập nhật các field (nếu value != NULL)
     *   3. Lưu vào DB
     *   4. Lần sau MedicationReminderScheduler chạy → dùng giá trị mới
     * 
     * Example:
     *   prescriptionService.updateSchedule(1000, LocalTime.of(9, 0), 10, true);
     *   // Thay đổi: giờ uống từ 8:00 → 9:00, nhắc trước 10 phút
     * 
     * @see #addSchedule(Long, LocalTime, Integer) - Thêm schedule mới
     * @see #deleteSchedule(Long) - Xóa schedule
     */
    @Transactional
    public MedicationSchedule updateSchedule(Long scheduleId, LocalTime timeOfDay, Integer reminderMinutesBefore, Boolean isActive) {
        // Lấy schedule hiện tại từ DB (throw error nếu không tồn tại)
        MedicationSchedule s = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy lịch uống"));
        // Cập nhật timeOfDay (nếu được cung cấp)
        if (timeOfDay != null) s.setTimeOfDay(timeOfDay);
        // Cập nhật reminderMinutesBefore (nếu được cung cấp)
        if (reminderMinutesBefore != null) s.setReminderMinutesBefore(reminderMinutesBefore);
        // Cập nhật isActive (nếu được cung cấp)
        if (isActive != null) s.setIsActive(isActive);
        // Lưu vào DB
        return scheduleRepository.save(s);
    }

    /**
     * Xóa lịch uống thuốc (CHỨC NĂNG 2)
     * 
     * Xóa 1 schedule + tất cả medication_history entries liên quan
     * Ví dụ: Elderly uống thuốc lúc 8h 100 lần, nếu xóa schedule → xóa hết 100 records
     * 
     * @param scheduleId - ID của schedule cần xóa
     * 
     * Database Cascade:
     *   DELETE FROM medication_history WHERE schedule_id = ?
     *   DELETE FROM medication_schedules WHERE id = ?
     * 
     * Transactional:
     *   - Đảm bảo atomicity
     * 
     * Side Effects:
     *   - Xóa tất cả medication_history entries cho schedule này
     *   - KHÔNG thể khôi phục
     *   - Caregiver sẽ mất lịch sử: Elderly có uống thuốc lúc 8h không?
     * 
     * Alternative (Recommended):
     *   - Thay vì xóa → Nên dùng updateSchedule(..., isActive=false)
     *   - Disable schedule thay vì xóa → Giữ lại lịch sử
     * 
     * @see #updateSchedule(Long, LocalTime, Integer, Boolean) - Disable schedule
     * @see #deleteMedication(Long) - Xóa toàn bộ medication
     * @see #delete(Long) - Xóa toàn bộ prescription
     */
    @Transactional
    public void deleteSchedule(Long scheduleId) {
        // Xóa schedule từ DB (cascade delete xảy ra tự động)
        scheduleRepository.deleteById(scheduleId);
    }
}
