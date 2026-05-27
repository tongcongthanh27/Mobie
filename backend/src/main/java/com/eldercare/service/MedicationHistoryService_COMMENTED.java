package com.eldercare.service;

import com.eldercare.dto.MedicationHistoryDto;
import com.eldercare.model.MedicationHistory;
import com.eldercare.model.MedicationSchedule;
import com.eldercare.model.enums.MedicationHistoryStatus;
import com.eldercare.repository.ElderlyCaregiverRepository;
import com.eldercare.repository.MedicationHistoryRepository;
import com.eldercare.repository.MedicationScheduleRepository;
import com.eldercare.repository.SystemConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * MedicationHistoryService - Business Logic cho xác nhận & ghi nhận uống thuốc
 * 
 * Liên quan đến các chức năng:
 *   - Chức năng 3: Xác nhận đã uống thuốc
 *   - Chức năng 4: Ghi nhận lịch sử uống thuốc
 * 
 * Các phương thức chính:
 *   - confirmTaken(): Xác nhận elderly đã uống
 *   - skip(): Ghi nhận elderly bỏ qua lần uống
 *   - autoMarkMissed(): Tự động đánh dấu "missed" nếu quá giờ không xác nhận
 *   - getHistoryByElderly(): Truy vấn lịch sử uống theo elderly
 * 
 * Database Tables:
 *   - medication_history: Ghi nhận mỗi lần uống (status: TAKEN, SKIPPED, MISSED, PENDING)
 *   - medication_schedules: Lịch uống (tương tác với medication_history)
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class MedicationHistoryService {

    // ==================== Repositories ====================
    private final MedicationHistoryRepository historyRepository;        // CRUD medication_history
    private final MedicationScheduleRepository scheduleRepository;      // Tìm medication schedules
    private final ElderlyCaregiverRepository elderlyCaregiverRepository; // Tìm caregivers của elderly
    private final SystemConfigRepository systemConfigRepository;        // Lấy system config (ví dụ: auto mark missed timeout)
    private final PushService pushService;                              // Gửi push notification
    private final SimpMessagingTemplate messagingTemplate;              // WebSocket broadcast

    /**
     * Xác nhận đã uống thuốc (CHỨC NĂNG 3)
     * 
     * Khi elderly bấm "Đã uống" trong app, hệ thống sẽ:
     *   1. Ghi nhận: Người này đã uống thuốc
     *   2. Lưu thời điểm: taken_at = hiện tại
     *   3. Cập nhật status = TAKEN
     *   4. Gửi thông báo real-time cho elderly & caregivers
     * 
     * @param scheduleId - ID của MedicationSchedule (lịch uống)
     * @param scheduledTime - Thời điểm lên lịch (ví dụ: 09:00 AM)
     * 
     * @return MedicationHistory - Ghi nhận mới tạo
     * 
     * Flow chi tiết:
     *   1. Tìm MedicationSchedule từ DB
     *      - Nếu không tìm → throw RuntimeException
     *   
     *   2. Tìm MedicationHistory đã tồn tại cho (scheduleId, scheduledTime) pair
     *      Query: SELECT * FROM medication_history
     *            WHERE schedule_id = ? AND scheduled_time = ?
     *      - Nếu có: Sử dụng record cũ
     *      - Nếu không: Tạo record mới
     *   
     *   3. Cập nhật:
     *      - status = TAKEN
     *      - takenAt = hiện tại
     *   
     *   4. INSERT/UPDATE vào DB
     *   
     *   5. Broadcast message:
     *      - Gửi WebSocket tới /topic/med-history/{elderlyId}
     *      - Gửi tới /topic/med-history/{caregiverId} (mỗi caregiver)
     *      - Cập nhật real-time trên app của elderly & caregiver
     * 
     * Database:
     *   - INSERT INTO medication_history 
     *     (schedule_id, scheduled_time, taken_at, status)
     *     VALUES (?, ?, NOW(), 'TAKEN')
     *     OR
     *   - UPDATE medication_history SET taken_at = NOW(), status = 'TAKEN'
     *     WHERE schedule_id = ? AND scheduled_time = ?
     * 
     * Side Effects:
     *   - Tạo/cập nhật record MedicationHistory
     *   - Broadcast real-time (WebSocket)
     *   - Giúp caregiver biết: elderly đã tuân thủ lịch uống
     * 
     * Ví dụ:
     *   confirmTaken(101L, LocalDateTime.parse("2024-01-15T09:00:00"))
     *   → Ghi nhận elderly uống lúc 09:05 (hiện tại)
     *   → Elderly & caregiver thấy ngay "Đã uống" trên app
     * 
     * @throws RuntimeException("Không tìm thấy lịch uống thuốc") nếu scheduleId không tồn tại
     * 
     * @see #broadcast - Gửi WebSocket message
     */
    @Transactional
    public MedicationHistory confirmTaken(Long scheduleId, LocalDateTime scheduledTime) {
        // Bước 1: Tìm schedule từ DB
        MedicationSchedule schedule = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy lịch uống thuốc"));

        // Bước 2: Tìm hoặc tạo MedicationHistory record
        MedicationHistory history = historyRepository.findByMedicationScheduleIdAndScheduledTime(scheduleId, scheduledTime)
                .orElse(MedicationHistory.builder()
                        .medicationSchedule(schedule)
                        .scheduledTime(scheduledTime)
                        .build());
        
        // Bước 3: Cập nhật status = TAKEN, takenAt = hiện tại
        history.setTakenAt(LocalDateTime.now());
        history.setStatus(MedicationHistoryStatus.TAKEN);
        
        // Bước 4: Lưu vào DB
        MedicationHistory saved = historyRepository.save(history);

        // Bước 5: Broadcast real-time message
        broadcast(saved);
        
        return saved;
    }

    /**
     * Ghi nhận bỏ qua lần uống thuốc (CHỨC NĂNG 3 mở rộng)
     * 
     * Khi elderly bấm "Bỏ qua" (lý do: quên, bệnh, phản ứng, v.v.)
     * 
     * @param scheduleId - ID của MedicationSchedule
     * @param scheduledTime - Thời điểm lên lịch
     * @param notes - Ghi chú lý do bỏ qua (ví dụ: "Bệnh dạ dày")
     * 
     * @return MedicationHistory - Ghi nhận với status = SKIPPED
     * 
     * Flow:
     *   1. Tìm MedicationSchedule
     *   2. Tìm hoặc tạo MedicationHistory
     *   3. Cập nhật: status = SKIPPED, takenAt = NOW(), notes = ghi chú
     *   4. Broadcast real-time
     * 
     * Database:
     *   UPDATE medication_history SET status = 'SKIPPED', taken_at = NOW(), notes = ?
     *   WHERE schedule_id = ? AND scheduled_time = ?
     * 
     * Side Effects:
     *   - Ghi nhận: elderly bỏ qua lần uống này
     *   - Caregiver có thể xem lý do
     *   - Broadcast real-time
     * 
     * @see MedicationHistoryStatus#SKIPPED
     */
    @Transactional
    public MedicationHistory skip(Long scheduleId, LocalDateTime scheduledTime, String notes) {
        // Tìm schedule
        MedicationSchedule schedule = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy lịch uống thuốc"));
        
        // Tìm hoặc tạo history
        MedicationHistory history = historyRepository.findByMedicationScheduleIdAndScheduledTime(scheduleId, scheduledTime)
                .orElse(MedicationHistory.builder()
                        .medicationSchedule(schedule)
                        .scheduledTime(scheduledTime)
                        .build());
        
        // Cập nhật: status = SKIPPED, takenAt = NOW(), notes = ghi chú
        history.setTakenAt(LocalDateTime.now());
        history.setStatus(MedicationHistoryStatus.SKIPPED);
        history.setNotes(notes);
        
        // Lưu vào DB
        MedicationHistory saved = historyRepository.save(history);

        // Broadcast real-time
        broadcast(saved);
        
        return saved;
    }

    /**
     * Tự động đánh dấu "missed" (CHỨC NĂNG 4 mở rộng)
     * 
     * Nếu elderly không xác nhận uống hay bỏ qua trong một khoảng thời gian nào đó (ví dụ: 60 phút),
     * hệ thống sẽ tự động đánh dấu: status = MISSED
     * 
     * Scheduler sẽ gọi method này định kỳ (ví dụ: mỗi 10 phút)
     * 
     * @param now - Thời điểm hiện tại
     * 
     * @return int - Số lượng records đã được đánh dấu MISSED
     * 
     * Flow chi tiết:
     *   1. Lấy config "med_auto_mark_missed_minutes" từ system_config (mặc định: 60 phút)
     *   
     *   2. Tính cutoff = now - minutes
     *      Ví dụ: now = 14:00, minutes = 60 → cutoff = 13:00
     *      → Những MedicationHistory với scheduledTime trước 13:00 và status=PENDING sẽ bị đánh dấu MISSED
     *   
     *   3. Query PENDING records:
     *      SELECT * FROM medication_history
     *      WHERE status = 'PENDING' AND scheduled_time < ?
     *   
     *   4. Lặp qua từng record:
     *      - Kiểm tra: status vẫn là PENDING không? (vì có thể elderly đã xác nhận trong khi scheduler chạy)
     *      - Nếu vẫn PENDING → cập nhật status = MISSED
     *      - Gửi push notification cho elderly & caregiver
     *   
     *   5. Trả về số lượng records đã được cập nhật
     * 
     * Database:
     *   - SELECT * FROM medication_history 
     *     WHERE status = 'PENDING' AND scheduled_time < ?
     *   - UPDATE medication_history SET status = 'MISSED'
     *     WHERE id = ? AND status = 'PENDING'
     * 
     * Side Effects:
     *   - Cập nhật status PENDING → MISSED
     *   - Gửi push notification: "⚠ Bỏ lỡ uống thuốc"
     *   - Gửi tới cả elderly và tất cả caregiver
     * 
     * Push Notification:
     *   Title: "⚠ Bỏ lỡ uống thuốc"
     *   Message: "Nguyễn Văn A đã bỏ lỡ: Aspirin"
     * 
     * Ví dụ:
     *   Lúc 13:00 AM: Elderly có lịch uống Aspirin
     *   Lúc 14:00 AM: Elderly không xác nhận, schedule tính:
     *                 14:00 - 60 phút = 13:00
     *                 → Aspirin (13:00) đã quá hạn → cập nhật MISSED
     *                 → Gửi alert cho elderly & caregiver
     * 
     * @see #getIntConfig - Lấy system config
     * @see #concat - Tạo list [elderlyId, ...caregiverIds]
     * @see PushService#sendToUsers - Gửi push notification
     */
    @Transactional
    public int autoMarkMissed(LocalDateTime now) {
        // Lấy config: bao nhiêu phút sau khi lên lịch mà chưa xác nhận → mark MISSED (mặc định: 60 phút)
        int minutes = getIntConfig("med_auto_mark_missed_minutes", 60);
        if (minutes <= 0) return 0;
        
        // Tính cutoff: Những lịch trước thời điểm này mà vẫn PENDING → MISSED
        LocalDateTime cutoff = now.minusMinutes(minutes);
        
        // Query PENDING records có scheduledTime < cutoff
        List<MedicationHistory> pending = historyRepository.findByStatusAndScheduledTimeBefore(MedicationHistoryStatus.PENDING, cutoff);
        
        int changed = 0;
        // Lặp qua từng record
        for (MedicationHistory h : pending) {
            // Kiểm tra lại: status vẫn PENDING không?
            // (vì có thể elderly đã xác nhận khi scheduler chạy)
            if (h.getStatus() != MedicationHistoryStatus.PENDING) continue;
            
            // Cập nhật status = MISSED
            h.setStatus(MedicationHistoryStatus.MISSED);
            historyRepository.save(h);
            changed++;

            // Gửi push notification cho elderly & caregivers
            try {
                // Lấy thông tin elderly từ nested relationships
                Long elderlyId = h.getMedicationSchedule().getMedication().getPrescription().getElderly().getId();
                String elderlyName = h.getMedicationSchedule().getMedication().getPrescription().getElderly().getFullName();
                String medName = h.getMedicationSchedule().getMedication().getName();
                
                // Lấy danh sách caregivers của elderly
                var caregivers = elderlyCaregiverRepository.findByElderly(h.getMedicationSchedule().getMedication().getPrescription().getElderly())
                        .stream().map(x -> x.getCaregiver().getId()).toList();
                
                // Gửi push notification cho elderly & caregivers
                pushService.sendToUsers(
                        concat(elderlyId, caregivers),  // [elderlyId, caregiver1, caregiver2, ...]
                        "⚠ Bỏ lỡ uống thuốc",           // Title
                        elderlyName + " đã bỏ lỡ: " + medName,  // Message
                        java.util.Map.of("type", "MISSED_MEDICATION", "elderlyId", elderlyId)
                );
            } catch (Exception ignored) {
                // Bỏ qua nếu lỗi khi gửi notification
            }
        }
        
        return changed;  // Trả về số lượng records đã cập nhật
    }

    /**
     * Lấy lịch sử uống thuốc của một người cao tuổi (CHỨC NĂNG 4)
     * 
     * Caregiver có thể xem: Ngày nào, ai uống gì, có uống hay không, bỏ qua bao nhiêu lần
     * 
     * @param elderlyId - ID của người cao tuổi
     * @param start - Thời điểm bắt đầu (ví dụ: 2024-01-01 00:00)
     * @param end - Thời điểm kết thúc (ví dụ: 2024-01-31 23:59)
     * 
     * @return List<MedicationHistory> - Danh sách lịch sử
     * 
     * Database Query:
     *   SELECT * FROM medication_history
     *   WHERE elderly_id = ?
     *     AND scheduled_time BETWEEN ? AND ?
     *   ORDER BY scheduled_time DESC
     * 
     * Ví dụ trả về:
     *   [
     *     {id: 1, medication: "Aspirin", scheduledTime: "09:00", takenAt: "09:05", status: "TAKEN"},
     *     {id: 2, medication: "Ibuprofen", scheduledTime: "14:00", takenAt: null, status: "MISSED"},
     *     {id: 3, medication: "Amoxicillin", scheduledTime: "20:00", takenAt: "19:55", status: "SKIPPED", notes: "Bệnh dạ dày"}
     *   ]
     * 
     * Use Cases:
     *   - Caregiver muốn kiểm tra: Elderly có tuân thủ lịch uống không?
     *   - Dùng để report cho bác sĩ: Compliance rate (%)
     *   - Phát hiện pattern: Ngày nào hay quên uống?
     * 
     * @see MedicationHistoryRepository - Complex query
     */
    public List<MedicationHistory> getHistoryByElderly(Long elderlyId, LocalDateTime start, LocalDateTime end) {
        // Query lịch sử uống từ DB (dùng complex query qua repository)
        return historyRepository.findByMedicationSchedule_Medication_Prescription_Elderly_IdAndScheduledTimeBetween(
                elderlyId, start, end);
    }

    /**
     * Lấy lịch sử uống của một lịch cụ thể (CHỨC NĂNG 4 mở rộng)
     * 
     * @param scheduleId - ID của MedicationSchedule
     * @param limit - Số lượng tối đa
     * 
     * @return List<MedicationHistory> - Danh sách lịch sử (mới nhất trước)
     * 
     * Database Query:
     *   SELECT * FROM medication_history
     *   WHERE schedule_id = ?
     *   ORDER BY scheduled_time DESC
     *   LIMIT limit
     * 
     * Ví dụ:
     *   getHistoryBySchedule(101L, 30)  // Lấy 30 lần uống gần nhất của lịch #101
     */
    public List<MedicationHistory> getHistoryBySchedule(Long scheduleId, int limit) {
        // Query paginated lịch sử
        return historyRepository.findByMedicationScheduleIdOrderByScheduledTimeDesc(
                scheduleId, PageRequest.of(0, limit));
    }

    /**
     * Helper: Lấy giá trị int từ system config
     * 
     * @param key - Tên config key (ví dụ: "med_auto_mark_missed_minutes")
     * @param defaultVal - Giá trị mặc định nếu không tìm thấy
     * 
     * @return int - Giá trị config
     * 
     * Flow:
     *   1. Query SystemConfig table WHERE key = ?
     *   2. Parse configValue string → int
     *   3. Nếu lỗi hoặc không tìm thấy → return defaultVal
     */
    private int getIntConfig(String key, int defaultVal) {
        try {
            return systemConfigRepository.findByConfigKey(key)
                    .map(c -> c.getConfigValue())      // Lấy value
                    .map(String::trim)                 // Trim spaces
                    .filter(v -> !v.isEmpty())         // Lọc empty
                    .map(Integer::parseInt)            // Parse int
                    .orElse(defaultVal);               // Default nếu không tìm
        } catch (Exception e) {
            return defaultVal;  // Lỗi parsing → default
        }
    }

    /**
     * Helper: Tạo list [elderlyId, ...caregiverIds]
     * 
     * Dùng để gửi push notification tới elderly + tất cả caregivers
     * 
     * @param elderlyId - ID của elderly (hoặc null)
     * @param caregiverIds - List IDs của caregiver
     * 
     * @return List - [elderlyId, caregiver1, caregiver2, ...]
     */
    private static List<Long> concat(Long elderlyId, List<Long> caregiverIds) {
        java.util.ArrayList<Long> list = new java.util.ArrayList<>();
        if (elderlyId != null) list.add(elderlyId);           // Thêm elderly ID
        if (caregiverIds != null) list.addAll(caregiverIds);  // Thêm caregiver IDs
        return list;
    }

    /**
     * Helper: Broadcast MedicationHistory change qua WebSocket
     * 
     * Gửi message real-time tới elderly & caregivers khi có thay đổi uống thuốc
     * 
     * @param h - MedicationHistory vừa được tạo/cập nhật
     * 
     * Flow:
     *   1. Lấy elderly ID từ nested relationship
     *   2. Tạo DTO
     *   3. Gửi WebSocket tới /topic/med-history/{elderlyId}
     *   4. Lặp qua tất cả caregivers, gửi /topic/med-history/{caregiverId}
     *   5. Nếu lỗi → bỏ qua (try-catch)
     * 
     * Side Effects:
     *   - Elderly & caregiver app nhận ngay message (không cần polling)
     *   - UI được cập nhật real-time
     * 
     * @see SimpMessagingTemplate#convertAndSend - Send WebSocket message
     */
    private void broadcast(MedicationHistory h) {
        try {
            // Validation
            if (h == null || h.getMedicationSchedule() == null) return;
            var p = h.getMedicationSchedule().getMedication().getPrescription();
            if (p == null || p.getElderly() == null) return;
            
            // Lấy elderly ID
            Long elderlyId = p.getElderly().getId();
            
            // Tạo DTO để gửi
            MedicationHistoryDto dto = MedicationHistoryDto.fromEntity(h);
            
            // Gửi WebSocket tới elderly
            messagingTemplate.convertAndSend("/topic/med-history/" + elderlyId, dto);
            
            // Gửi WebSocket tới tất cả caregiver của elderly
            elderlyCaregiverRepository.findByElderly(p.getElderly()).forEach(link ->
                    messagingTemplate.convertAndSend("/topic/med-history/" + link.getCaregiver().getId(), dto)
            );
        } catch (Exception ignored) {
            // Bỏ qua lỗi WebSocket (ví dụ: connection lỗi)
        }
    }
}
