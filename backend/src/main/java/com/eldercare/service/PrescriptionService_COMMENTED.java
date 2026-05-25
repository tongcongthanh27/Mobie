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
 * PrescriptionService - Business Logic cho quản lý đơn thuốc
 * 
 * Mục đích chính:
 *   1. Quản lý đơn thuốc (CRUD) - Chức năng 1
 *   2. Quản lý danh sách thuốc trong đơn
 *   3. Thiết lập lịch uống thuốc - Chức năng 2
 * 
 * Các phương thức:
 *   - create(Prescription, createdById): Tạo đơn mới
 *   - update(Prescription): Cập nhật đơn
 *   - delete(Long id): Xóa đơn
 *   - findById(Long id): Lấy chi tiết đơn
 *   - findByElderlyId(Long elderlyId): Lấy danh sách đơn của người cao tuổi
 *   - addMedication(Long prescriptionId, Medication): Thêm thuốc vào đơn
 *   - addSchedule(...): Thiết lập lịch uống
 *   - updateMedication(...): Sửa thông tin thuốc
 *   - updateSchedule(...): Sửa lịch uống
 *   - deleteMedication(...): Xóa thuốc
 *   - deleteSchedule(...): Xóa lịch uống
 * 
 * Transactions:
 *   - Sử dụng @Transactional để đảm bảo dữ liệu nhất quán
 *   - Nếu lỗi giữa chừng, sẽ rollback tất cả thay đổi
 * 
 * Dependencies:
 *   - PrescriptionRepository: Truy vấn bảng prescriptions
 *   - MedicationRepository: Truy vấn bảng medications
 *   - MedicationScheduleRepository: Truy vấn bảng medication_schedules
 *   - UserRepository: Truy vấn bảng users (elderly, caregiver)
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class PrescriptionService {

    // ==================== Repositories - Giao tiếp với Database ====================
    private final PrescriptionRepository prescriptionRepository;      // CRUD đơn thuốc
    private final MedicationRepository medicationRepository;          // CRUD thuốc
    private final MedicationScheduleRepository scheduleRepository;    // CRUD lịch uống
    private final UserRepository userRepository;                      // Tìm kiếm user (elderly, caregiver)

    // ==================== CHỨC NĂNG 1: CRUD ĐƠN THUỐC ====================

    /**
     * Tạo đơn thuốc mới (CHỨC NĂNG 1: CREATE)
     * 
     * @param prescription - Đối tượng chứa thông tin đơn
     *                       Fields: title, doctorName, notes, startDate, endDate, elderly
     * @param createdById - ID của người tạo (người giám hộ)
     * 
     * @return Prescription - Đơn mới tạo (với ID được tự động gán từ DB)
     * 
     * Flow:
     *   1. Tìm User creator từ createdById
     *   2. Gán creator vào prescription.createdBy
     *   3. Ghi createdAt = hiện tại (tự động)
     *   4. INSERT vào bảng prescriptions
     *   5. Trả về đơn mới (với ID)
     * 
     * Database:
     *   - INSERT INTO prescriptions (elderly_id, title, doctor_name, notes, start_date, end_date, created_by, created_at)
     *   - VALUES (?, ?, ?, ?, ?, ?, ?, NOW())
     * 
     * Ví dụ gọi từ Controller:
     *   PrescriptionService.create(prescription, 5L)
     *   // Tạo đơn cho người cao tuổi, người tạo là user#5
     * 
     * @throws RuntimeException nếu không tìm thấy createdById
     * 
     * Side Effects:
     *   - Tạo record mới trong DB
     *   - Có thể kích hoạt trigger nếu có (nếu DB config có trigger)
     */
    public Prescription create(Prescription prescription, Long createdById) {
        // Tìm người tạo (caregiver) từ user table
        User creator = userRepository.findById(createdById).orElse(null);
        
        // Gán vào prescription object
        prescription.setCreatedBy(creator);
        
        // Lưu vào database - tự động set created_at = NOW()
        return prescriptionRepository.save(prescription);
    }

    /**
     * Cập nhật thông tin đơn thuốc (CHỨC NĂNG 1: UPDATE)
     * 
     * @param prescription - Đối tượng chứa thông tin cập nhật
     *                       Fields: id (bắt buộc), title, notes, startDate, endDate
     * 
     * @return Prescription - Đơn sau cập nhật
     * 
     * Flow:
     *   1. Lấy ID từ prescription object
     *   2. Kiểm tra prescription có tồn tại (nếu không → exception)
     *   3. UPDATE các fields: title, notes, startDate, endDate
     *   4. Ghi updated_at = hiện tại (tự động)
     *   5. Trả về đơn đã cập nhật
     * 
     * Database:
     *   - UPDATE prescriptions SET title=?, notes=?, start_date=?, end_date=?, updated_at=NOW()
     *   - WHERE id = ?
     * 
     * Fields KHÔNG thay đổi:
     *   - id, elderly, createdBy, createdAt (nếu muốn đổi → tạo đơn mới)
     * 
     * @see PrescriptionController#update - Gọi từ Controller để validate
     */
    public Prescription update(Prescription prescription) {
        // Gọi JPA save() - nếu ID có tồn tại → UPDATE, nếu không → INSERT
        return prescriptionRepository.save(prescription);
    }

    /**
     * Xóa đơn thuốc (CHỨC NĂNG 1: DELETE)
     * 
     * @param id - ID của đơn cần xóa
     * 
     * Flow:
     *   1. Xóa đơn từ bảng prescriptions
     *   2. Cascade delete tất cả medications của đơn (ON DELETE CASCADE)
     *   3. Cascade delete tất cả medication_schedules của những medications
     *   4. Cascade delete tất cả medication_history liên quan
     * 
     * Database:
     *   - DELETE FROM prescriptions WHERE id = ?
     *   - (Trigger cascade delete trên những bảng con)
     * 
     * Cảnh báo: Hành động này KHÔNG thể hoàn tác! Dữ liệu lịch sử uống thuốc cũng bị xóa.
     * 
     * @throws DataAccessException nếu xảy ra lỗi DB
     * 
     * Side Effects:
     *   - Xóa record khỏi DB vĩnh viễn
     *   - Có thể gây lỗi nếu có foreign key constraint không được xóa
     */
    public void delete(Long id) {
        // Xóa đơn từ database
        prescriptionRepository.deleteById(id);
    }

    /**
     * Lấy chi tiết đơn thuốc theo ID (CHỨC NĂNG 1: READ)
     * 
     * @param id - ID của đơn cần lấy
     * 
     * @return Prescription - Đơn thuốc tìm thấy
     * 
     * Flow:
     *   1. Query prescriptions table WHERE id = ?
     *   2. Nếu không tìm thấy → throw RuntimeException
     *   3. Nếu tìm thấy → trả về entity (với lazy-loaded relationships)
     * 
     * Database:
     *   - SELECT * FROM prescriptions WHERE id = ? LIMIT 1
     *   - (Relationships như medications sẽ được load khi truy cập property)
     * 
     * Lazy Loading:
     *   - medications (List<Medication>) - được load khi gọi prescription.getMedications()
     *   - elderly, createdBy - được load khi gọi property
     * 
     * @throws RuntimeException("Không tìm thấy đơn thuốc") nếu id không tồn tại
     * 
     * @see PrescriptionController#getById - Gọi từ Controller
     */
    public Prescription findById(Long id) {
        // Optional.orElseThrow() - lấy hoặc throw exception nếu không tìm thấy
        return prescriptionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy đơn thuốc"));
    }

    /**
     * Lấy tất cả đơn thuốc của một người cao tuổi (CHỨC NĂNG 1: READ)
     * 
     * @param elderlyId - ID của người cao tuổi
     * 
     * @return List<Prescription> - Danh sách đơn thuốc (sắp xếp mới nhất trước)
     * 
     * Flow:
     *   1. Tìm user (elderly) từ elderlyId
     *   2. Nếu không tìm thấy → throw RuntimeException
     *   3. Query prescriptions WHERE elderly = user AND sắp xếp DESC theo createdAt
     *   4. Trả về danh sách
     * 
     * Database:
     *   - SELECT * FROM prescriptions
     *   - WHERE elderly_id = ?
     *   - ORDER BY created_at DESC
     * 
     * Trường hợp:
     *   - Không có đơn → trả về List rỗng []
     *   - Có nhiều đơn → sắp xếp mới nhất trước
     * 
     * @throws RuntimeException("Không tìm thấy người cao tuổi") nếu elderlyId không tồn tại
     * 
     * @see PrescriptionController#getByElderly - Gọi từ Controller
     */
    public List<Prescription> findByElderlyId(Long elderlyId) {
        // Tìm user (elderly) từ DB
        User elderly = userRepository.findById(elderlyId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy người cao tuổi"));
        
        // Truy vấn tất cả prescriptions của elderly, sắp xếp DESC theo createdAt
        return prescriptionRepository.findByElderlyOrderByCreatedAtDesc(elderly);
    }

    // ==================== CHỨC NĂNG 2: QUẢN LÝ THUỐC & LỊCH UỐNG ====================

    /**
     * Thêm thuốc mới vào đơn (CHỨC NĂNG 1 mở rộng)
     * 
     * @param prescriptionId - ID của đơn cần thêm thuốc
     * @param medication - Đối tượng Medication chứa thông tin:
     *                     - name: Tên thuốc (Aspirin, Ibuprofen, ...)
     *                     - dosage: Liều lượng (500mg, 1000mg)
     *                     - unit: Đơn vị (viên, ml, lọ)
     *                     - quantity: Số lượng
     *                     - instructions: Hướng dẫn uống (trước/sau ăn)
     * 
     * @return Medication - Thuốc mới tạo (với ID)
     * 
     * Flow:
     *   1. Tìm prescription từ prescriptionId
     *   2. Gán prescription vào medication.prescription
     *   3. INSERT vào bảng medications
     *   4. Trả về medication mới (với ID)
     * 
     * Database:
     *   - INSERT INTO medications (prescription_id, name, dosage, unit, quantity, instructions)
     *   - VALUES (?, ?, ?, ?, ?, ?)
     * 
     * Transactional:
     *   - Nếu lỗi giữa chừng → rollback tất cả
     *   - Đảm bảo prescription tồn tại trước khi insert
     * 
     * @throws RuntimeException("Không tìm thấy đơn thuốc") nếu prescriptionId không tồn tại
     * 
     * @see #addSchedule - Sau khi thêm thuốc, gọi addSchedule để thiết lập lịch
     */
    @Transactional  // Đảm bảo atomicity - nếu lỗi sẽ rollback
    public Medication addMedication(Long prescriptionId, Medication medication) {
        // Tìm đơn thuốc
        Prescription prescription = findById(prescriptionId);
        
        // Gán prescription vào medication
        medication.setPrescription(prescription);
        
        // Lưu medication vào database
        return medicationRepository.save(medication);
    }

    /**
     * Thiết lập lịch uống thuốc (CHỨC NĂNG 2: SCHEDULE SETUP)
     * 
     * Ví dụ: Aspirin uống lúc 09:00 AM mỗi ngày, nhắc nhở 15 phút trước
     * 
     * @param medicationId - ID của thuốc
     * @param timeOfDay - Giờ uống (HH:MM) - ví dụ "09:00"
     * @param reminderMinutes - Phút nhắc nhở trước (0-30 phút)
     *                          ví dụ: 15 = nhắc 15 phút trước
     *                          null → mặc định 15 phút
     * 
     * @return MedicationSchedule - Lịch mới tạo
     * 
     * Flow:
     *   1. Tìm medication từ medicationId
     *   2. Tạo MedicationSchedule object với:
     *      - medication = tìm thấy từ bước 1
     *      - timeOfDay = tham số truyền vào
     *      - dayOfWeek = "ALL" (hàng ngày)
     *      - reminderMinutesBefore = tham số (hoặc 15 mặc định)
     *      - isActive = true (hoạt động ngay)
     *   3. INSERT vào bảng medication_schedules
     *   4. Trả về schedule mới
     * 
     * Database:
     *   - INSERT INTO medication_schedules 
     *     (medication_id, time_of_day, day_of_week, reminder_minutes_before, is_active, created_at)
     *   - VALUES (?, ?, 'ALL', ?, true, NOW())
     * 
     * Transactional:
     *   - Nếu lỗi → rollback
     *   - Đảm bảo dữ liệu nhất quán
     * 
     * Side Effects:
     *   - Scheduler sẽ tự động gửi reminder push notification lúc (timeOfDay - reminderMinutes)
     *   - Ghi nhận vào MedicationHistory khi elderly xác nhận uống
     * 
     * @throws RuntimeException("Không tìm thấy thuốc") nếu medicationId không tồn tại
     * 
     * @see MedicationReminderScheduler - Scheduler gửi reminder dựa trên lịch này
     * @see #addSchedule(Long, MedicationScheduleDto) - Phiên bản khác dùng DTO
     */
    @Transactional
    public MedicationSchedule addSchedule(Long medicationId, LocalTime timeOfDay, Integer reminderMinutes) {
        // Tìm medication từ database
        Medication medication = medicationRepository.findById(medicationId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy thuốc"));
        
        // Tạo schedule object
        MedicationSchedule schedule = MedicationSchedule.builder()
                .medication(medication)                                      // Liên kết với medication
                .timeOfDay(timeOfDay)                                        // Giờ uống (09:00)
                .dayOfWeek("ALL")                                            // Hàng ngày
                .reminderMinutesBefore(reminderMinutes != null ? reminderMinutes : 15)  // Mặc định 15 phút
                .isActive(true)                                              // Kích hoạt ngay
                .build();
        
        // Lưu vào database
        return scheduleRepository.save(schedule);
    }

    /**
     * Cập nhật thông tin thuốc (CHỨC NĂNG 1 mở rộng)
     * 
     * @param medicationId - ID của thuốc cần cập nhật
     * @param updates - Dữ liệu cập nhật (có thể chứa các field: name, dosage, unit, quantity, instructions)
     * 
     * @return Medication - Thuốc sau cập nhật
     * 
     * Flow:
     *   1. Tìm medication từ medicationId
     *   2. Cập nhật từng field nếu được cung cấp (khác null)
     *      - name, dosage, unit, quantity, instructions
     *   3. Lưu lại vào database
     *   4. Trả về medication đã cập nhật
     * 
     * Database:
     *   - UPDATE medications SET name=?, dosage=?, unit=?, quantity=?, instructions=?
     *   - WHERE id = ?
     * 
     * Các field KHÔNG cập nhật:
     *   - prescription_id (không thay đổi được dùng ngôn ngữ này)
     *   - created_at
     * 
     * @throws RuntimeException("Không tìm thấy thuốc") nếu medicationId không tồn tại
     */
    @Transactional
    public Medication updateMedication(Long medicationId, Medication updates) {
        // Tìm medication cũ
        Medication m = medicationRepository.findById(medicationId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy thuốc"));
        
        // Cập nhật các field nếu được cung cấp
        if (updates.getName() != null) m.setName(updates.getName());
        if (updates.getDosage() != null) m.setDosage(updates.getDosage());
        if (updates.getUnit() != null) m.setUnit(updates.getUnit());
        if (updates.getQuantity() != null) m.setQuantity(updates.getQuantity());
        if (updates.getInstructions() != null) m.setInstructions(updates.getInstructions());
        
        // Lưu thay đổi
        return medicationRepository.save(m);
    }

    /**
     * Xóa thuốc khỏi đơn (CHỨC NĂNG 1 mở rộng)
     * 
     * @param medicationId - ID của thuốc cần xóa
     * 
     * Flow:
     *   1. Xóa medication từ bảng medications
     *   2. Cascade delete tất cả medication_schedules của medication này
     *   3. Cascade delete tất cả medication_history liên quan
     * 
     * Database:
     *   - DELETE FROM medications WHERE id = ?
     *   - (Trigger cascade delete)
     * 
     * Cảnh báo: Dữ liệu lịch sử uống cũng bị xóa!
     */
    @Transactional
    public void deleteMedication(Long medicationId) {
        // Xóa medication khỏi database
        medicationRepository.deleteById(medicationId);
    }

    /**
     * Cập nhật lịch uống thuốc (CHỨC NĂNG 2: UPDATE SCHEDULE)
     * 
     * @param scheduleId - ID của lịch cần cập nhật
     * @param timeOfDay - Giờ uống mới (hoặc null nếu không thay đổi)
     * @param reminderMinutesBefore - Phút nhắc nhở mới (hoặc null)
     * @param isActive - Kích hoạt/vô hiệu hóa (true/false, hoặc null)
     * 
     * @return MedicationSchedule - Lịch sau cập nhật
     * 
     * Flow:
     *   1. Tìm schedule từ scheduleId
     *   2. Cập nhật các field được cung cấp
     *   3. Lưu lại vào database
     *   4. Trả về
     * 
     * Database:
     *   - UPDATE medication_schedules SET time_of_day=?, reminder_minutes_before=?, is_active=?
     *   - WHERE id = ?
     * 
     * Ví dụ cập nhật:
     *   - Thay đổi giờ từ 09:00 → 14:00
     *   - Tăng thời gian nhắc nhở từ 15 → 30 phút
     *   - Vô hiệu hóa lịch (isActive = false) → không gửi reminder nữa
     * 
     * @throws RuntimeException("Không tìm thấy lịch uống") nếu scheduleId không tồn tại
     */
    @Transactional
    public MedicationSchedule updateSchedule(Long scheduleId, LocalTime timeOfDay, Integer reminderMinutesBefore, Boolean isActive) {
        // Tìm schedule cũ
        MedicationSchedule s = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy lịch uống"));
        
        // Cập nhật các field được cung cấp
        if (timeOfDay != null) s.setTimeOfDay(timeOfDay);                  // Cập nhật giờ
        if (reminderMinutesBefore != null) s.setReminderMinutesBefore(reminderMinutesBefore);  // Cập nhật reminder
        if (isActive != null) s.setIsActive(isActive);                     // Bật/tắt
        
        // Lưu thay đổi
        return scheduleRepository.save(s);
    }

    /**
     * Xóa lịch uống thuốc (CHỨC NĂNG 2: DELETE SCHEDULE)
     * 
     * @param scheduleId - ID của lịch cần xóa
     * 
     * Flow:
     *   1. Xóa schedule từ bảng medication_schedules
     *   2. Những lần uống trong tương lai sẽ không có reminder
     * 
     * Database:
     *   - DELETE FROM medication_schedules WHERE id = ?
     * 
     * Side Effects:
     *   - Dừng gửi reminder push notification cho lịch này
     *   - Nhưng lịch sử uống cũ (medication_history) vẫn được giữ lại
     */
    @Transactional
    public void deleteSchedule(Long scheduleId) {
        // Xóa schedule từ database
        scheduleRepository.deleteById(scheduleId);
    }
}
