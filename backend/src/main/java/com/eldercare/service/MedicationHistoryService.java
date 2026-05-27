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
 * MedicationHistoryService - Business logic cho lịch sử uống thuốc (Chức năng 3, 4)
 * 
 * Mục đích:
 *   - Chức năng 3: Xác nhận đã uống thuốc (confirmTaken, skip)
 *   - Chức năng 4: Ghi nhận lịch sử uống thuốc (getHistoryByElderly, getHistoryBySchedule)
 * 
 * Các phương thức chính:
 *   1. confirmTaken(): Elderly xác nhận đã uống → Status=TAKEN
 *   2. skip(): Elderly bỏ qua (skip) → Status=SKIPPED
 *   3. autoMarkMissed(): Scheduler tự động đánh dấu MISSED nếu quá deadline
 *   4. getHistoryByElderly(): Caregiver xem lịch sử uống của elderly
 *   5. getHistoryBySchedule(): Xem lịch sử 1 schedule cụ thể
 * 
 * Medication History Status:
 *   - PENDING: Lịch uống thiết lập nhưng chưa qua giờ
 *   - TAKEN: Elderly xác nhận đã uống
 *   - SKIPPED: Elderly chủ động bỏ qua (có note giải thích)
 *   - MISSED: Quá deadline mà vẫn PENDING → Tự động chuyển MISSED (sau ~60 phút)
 * 
 * Auto Mark Missed Logic:
 *   - Scheduler chạy mỗi phút: autoMarkMissed()
 *   - Kiểm tra: Có record nào PENDING + (now - scheduledTime) > 60 phút không?
 *   - Nếu có → Đánh dấu MISSED + gửi push notification cho elderly & caregivers
 * 
 * Database Schema:
 *   - medication_history: id, schedule_id, scheduled_time, status, taken_at, notes, created_at
 * 
 * Cascade Delete:
 *   - Xóa medication_schedule → xóa tất cả medication_history entries
 * 
 * Real-time Features:
 *   - WebSocket broadcast khi confirmTaken/skip → elderly & caregivers nhận realtime
 *   - Push notification khi auto-mark MISSED
 * 
 * Dependencies:
 *   - MedicationHistoryRepository: Query/Save medication_history
 *   - MedicationScheduleRepository: Lấy schedule info
 *   - ElderlyCaregiverRepository: Tìm caregivers của elderly
 *   - SystemConfigRepository: Lấy timeout config (med_auto_mark_missed_minutes)
 *   - PushService: Gửi push notification
 *   - SimpMessagingTemplate: WebSocket broadcast
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class MedicationHistoryService {

    // Repository để truy vấn & lưu medication_history
    private final MedicationHistoryRepository historyRepository;
    // Repository để lấy thông tin medication_schedule
    private final MedicationScheduleRepository scheduleRepository;
    // Repository để tìm caregivers của elderly
    private final ElderlyCaregiverRepository elderlyCaregiverRepository;
    // Repository để lấy system config (med_auto_mark_missed_minutes)
    private final SystemConfigRepository systemConfigRepository;
    // Service để gửi push notification
    private final PushService pushService;
    // WebSocket template để broadcast realtime medication history update
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * Xác nhận đã uống thuốc (CHỨC NĂNG 3)
     * 
     * Elderly xác nhận: "Tôi đã uống thuốc vào lúc này"
     * Status chuyển từ PENDING → TAKEN
     * 
     * @param scheduleId - ID của medication_schedule
     * @param scheduledTime - Giờ uống lập kế hoạch (ví dụ: 08:00)
     *                        → Dùng để identify unique (schedule_id + scheduled_time)
     * 
     * @return MedicationHistory object:
     *         {
     *           "id": 1000,
     *           "scheduleId": 100,
     *           "scheduledTime": "2024-01-15 08:00:00",
     *           "status": "TAKEN",
     *           "takenAt": "2024-01-15 08:05:30",
     *           "notes": null
     *         }
     * 
     * Database:
     *   1. Nếu medication_history (schedule_id + scheduled_time) chưa tồn tại:
     *      INSERT INTO medication_history (schedule_id, scheduled_time, status, taken_at, created_at)
     *      VALUES (?, ?, 'TAKEN', NOW(), NOW())
     *   2. Nếu đã tồn tại (PENDING):
     *      UPDATE medication_history
     *      SET status = 'TAKEN', taken_at = NOW()
     *      WHERE schedule_id = ? AND scheduled_time = ?
     * 
     * Transactional:
     *   - Đảm bảo atomicity: Nếu error → rollback
     * 
     * Real-time Sync:
     *   - broadcast() gửi WebSocket:
     *     * /topic/med-history/{elderlyId} → elderly nhận
     *     * /topic/med-history/{caregiverId} → caregiver(s) nhận
     *   - Caregiver xem realtime: Elderly vừa xác nhận uống thuốc
     * 
     * Upsert Logic:
     *   - Lần đầu: Tạo record mới (PENDING → TAKEN)
     *   - Lần sau: Nếu PENDING → cập nhật TAKEN (idempotent)
     *   - Nếu đã TAKEN → cập nhật lại (replace taken_at)
     * 
     * Flow:
     *   1. App (elderly) → POST /api/medication-history/confirm
     *   2. Controller parse request → gọi confirmTaken(scheduleId, scheduledTime)
     *   3. Service kiểm tra: Có record (schedule_id + scheduled_time) trong DB không?
     *   4. Nếu không → tạo mới (PENDING)
     *   5. Cập nhật: status=TAKEN, taken_at=NOW()
     *   6. Lưu vào DB
     *   7. broadcast() → WebSocket → elderly & caregivers
     *   8. Caregiver xem: "Elderly đã uống thuốc lúc 08:05"
     * 
     * @see #skip(Long, LocalDateTime, String) - Elderly bỏ qua thuốc
     * @see #autoMarkMissed(LocalDateTime) - Tự động MISSED nếu quá deadline
     * @see #broadcast(MedicationHistory) - WebSocket sync
     */
    @Transactional
    public MedicationHistory confirmTaken(Long scheduleId, LocalDateTime scheduledTime) {
        // Lấy schedule từ DB (throw error nếu không tồn tại)
        MedicationSchedule schedule = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy lịch uống thuốc"));

        // Kiểm tra: Có record medication_history cho (schedule_id + scheduled_time) không?
        // Nếu không → tạo mới (PENDING)
        MedicationHistory history = historyRepository.findByMedicationScheduleIdAndScheduledTime(scheduleId, scheduledTime)
                .orElse(MedicationHistory.builder()
                        .medicationSchedule(schedule)
                        .scheduledTime(scheduledTime)
                        .build());
        // Cập nhật: ghi nhận lúc mấy giờ elderly xác nhận uống
        history.setTakenAt(LocalDateTime.now());
        // Cập nhật status: PENDING → TAKEN
        history.setStatus(MedicationHistoryStatus.TAKEN);
        // Lưu vào DB
        MedicationHistory saved = historyRepository.save(history);

        // Gửi WebSocket realtime: elderly & caregivers nhận ngay
        broadcast(saved);
        return saved;
    }

    /**
     * Bỏ qua (Skip) uống thuốc (CHỨC NĂNG 3)
     * 
     * Elderly chủ động bỏ qua: "Tôi không muốn uống thuốc lần này"
     * Có thể ghi chú lý do: "Ăn cơm rồi quên", "Bị buồn nôn", v.v.
     * 
     * @param scheduleId - ID của medication_schedule
     * @param scheduledTime - Giờ uống lập kế hoạch
     * @param notes - Ghi chú lý do bỏ qua (optional)
     * 
     * @return MedicationHistory object:
     *         {
     *           "id": 1001,
     *           "scheduleId": 100,
     *           "scheduledTime": "2024-01-15 12:00:00",
     *           "status": "SKIPPED",
     *           "takenAt": "2024-01-15 12:02:00",
     *           "notes": "Bị buồn nôn"
     *         }
     * 
     * Database:
     *   UPDATE medication_history
     *   SET status = 'SKIPPED', taken_at = NOW(), notes = ?
     *   WHERE schedule_id = ? AND scheduled_time = ?
     * 
     * Transactional:
     *   - Đảm bảo atomicity
     * 
     * Real-time Sync:
     *   - broadcast() gửi WebSocket → elderly & caregivers
     * 
     * Caregiver Notification:
     *   - Caregiver xem: "Elderly bỏ qua lúc 12:00 (bị buồn nôn)"
     *   - Dùng để phát hiện: Elderly thường bỏ qua thuốc nào? Lúc mấy giờ?
     * 
     * Flow:
     *   1. Elderly app → POST /api/medication-history/skip
     *   2. App send: scheduleId, scheduledTime, notes
     *   3. Controller gọi skip(scheduleId, scheduledTime, notes)
     *   4. Service tạo/update record
     *   5. Cập nhật: status=SKIPPED, notes={notes}
     *   6. broadcast() → WebSocket
     * 
     * @see #confirmTaken(Long, LocalDateTime) - Xác nhận uống
     * @see #autoMarkMissed(LocalDateTime) - Tự động MISSED
     * @see #broadcast(MedicationHistory) - WebSocket sync
     */
    @Transactional
    public MedicationHistory skip(Long scheduleId, LocalDateTime scheduledTime, String notes) {
        // Lấy schedule từ DB (throw error nếu không tồn tại)
        MedicationSchedule schedule = scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy lịch uống thuốc"));
        // Kiểm tra: Có record medication_history cho (schedule_id + scheduled_time) không?
        // Nếu không → tạo mới (PENDING)
        MedicationHistory history = historyRepository.findByMedicationScheduleIdAndScheduledTime(scheduleId, scheduledTime)
                .orElse(MedicationHistory.builder()
                        .medicationSchedule(schedule)
                        .scheduledTime(scheduledTime)
                        .build());
        // Ghi nhận lúc mấy giờ elderly bấm skip
        history.setTakenAt(LocalDateTime.now());
        // Cập nhật status: PENDING → SKIPPED
        history.setStatus(MedicationHistoryStatus.SKIPPED);
        // Ghi chú lý do bỏ qua (nếu được cung cấp)
        history.setNotes(notes);
        // Lưu vào DB
        MedicationHistory saved = historyRepository.save(history);

        // Gửi WebSocket realtime: elderly & caregivers nhận ngay
        broadcast(saved);
        return saved;
    }

    /**
     * Tự động đánh dấu MISSED nếu quá deadline (CHỨC NĂNG 4)
     * 
     * Scheduler chạy mỗi phút:
     *   - Kiểm tra: Có record nào PENDING + (now - scheduledTime) > timeout không?
     *   - Nếu có → Tự động MISSED
     *   - Gửi push notification: Elderly & caregivers biết "missed"
     * 
     * @param now - Thời gian hiện tại
     * 
     * @return Số lượng records được chuyển từ PENDING → MISSED
     * 
     * Default Timeout:
     *   - med_auto_mark_missed_minutes = 60 phút (configurable)
     *   - Ví dụ: scheduledTime=08:00, now=09:05 → (now - scheduledTime) = 65 phút > 60 → MISSED
     * 
     * Database Query:
     *   SELECT * FROM medication_history
     *   WHERE status = 'PENDING'
     *   AND scheduled_time < (now - 60 minutes)
     * 
     *   UPDATE medication_history
     *   SET status = 'MISSED'
     *   WHERE id = ?
     * 
     * Push Notification:
     *   {
     *     "title": "⚠ Bỏ lỡ uống thuốc",
     *     "body": "Nguyễn Văn A đã bỏ lỡ: Paracetamol",
     *     "data": {
     *       "type": "MISSED_MEDICATION",
     *       "elderlyId": 10
     *     }
     *   }
     * 
     * Recipient:
     *   - Gửi tới: Elderly + Caregivers (concat)
     *   - Dùng push service để notify cả offline users
     * 
     * Flow (Scheduler):
     *   1. MedicationReminderScheduler chạy mỗi phút
     *   2. Gọi autoMarkMissed(LocalDateTime.now())
     *   3. Service query: PENDING + (now - scheduledTime) > timeout
     *   4. Với mỗi record:
     *      a. Cập nhật status=MISSED
     *      b. Lưu vào DB
     *      c. Tạo push notification + gửi
     *   5. Return số records thay đổi
     * 
     * System Config:
     *   - Tính linh hoạt: admin có thể thay đổi timeout qua system_config table
     *   - Key: "med_auto_mark_missed_minutes"
     *   - Default: 60 phút
     *   - Nếu config không tồn tại hoặc invalid → fallback default
     * 
     * Error Handling:
     *   - Nếu push notification fail → bỏ qua (try-catch)
     *   - Nếu DB query fail → exception propagate
     * 
     * Idempotency:
     *   - Nếu record đã TAKEN/SKIPPED → bỏ qua (check if status != PENDING)
     *   - Chỉ PENDING records mới được chuyển MISSED
     * 
     * @see MedicationReminderScheduler - Scheduler gọi method này
     * @see SystemConfigRepository - Lấy timeout config
     * @see #getIntConfig(String, int) - Parse config value
     */
    @Transactional
    public int autoMarkMissed(LocalDateTime now) {
        // Lấy timeout từ system config (default: 60 phút)
        int minutes = getIntConfig("med_auto_mark_missed_minutes", 60);
        // Nếu config là 0 hoặc negative → không auto mark, return 0
        if (minutes <= 0) return 0;
        // Tính deadline: now - {minutes} (ví dụ: now - 60 phút)
        LocalDateTime cutoff = now.minusMinutes(minutes);
        // Query: Tất cả PENDING records có scheduled_time < cutoff
        List<MedicationHistory> pending = historyRepository.findByStatusAndScheduledTimeBefore(MedicationHistoryStatus.PENDING, cutoff);
        int changed = 0;
        // Duyệt từng record
        for (MedicationHistory h : pending) {
            // Double-check: Nếu đã TAKEN/SKIPPED → bỏ qua (tránh race condition)
            if (h.getStatus() != MedicationHistoryStatus.PENDING) continue;
            // Cập nhật status: PENDING → MISSED
            h.setStatus(MedicationHistoryStatus.MISSED);
            // Lưu vào DB
            historyRepository.save(h);
            // Tăng counter
            changed++;

            // Gửi push notification
            try {
                // Lấy elderly ID
                Long elderlyId = h.getMedicationSchedule().getMedication().getPrescription().getElderly().getId();
                // Lấy elderly name
                String elderlyName = h.getMedicationSchedule().getMedication().getPrescription().getElderly().getFullName();
                // Lấy medication name
                String medName = h.getMedicationSchedule().getMedication().getName();
                // Lấy list caregiver IDs
                var caregivers = elderlyCaregiverRepository.findByElderly(h.getMedicationSchedule().getMedication().getPrescription().getElderly())
                        .stream().map(x -> x.getCaregiver().getId()).toList();
                // Gửi push notification đến: elderly + caregivers
                pushService.sendToUsers(
                        concat(elderlyId, caregivers),
                        "⚠ Bỏ lỡ uống thuốc",
                        elderlyName + " đã bỏ lỡ: " + medName,
                        java.util.Map.of("type", "MISSED_MEDICATION", "elderlyId", elderlyId)
                );
            } catch (Exception ignored) {
                // Bỏ qua exception nếu push notification fail
            }
        }
        // Return số records được thay đổi
        return changed;
    }

    /**
     * Lấy lịch sử uống thuốc của elderly trong khoảng thời gian (CHỨC NĂNG 4)
     * 
     * Caregiver muốn xem: Elderly uống thuốc như thế nào trong 1 tuần/tháng?
     * Phát hiện pattern: Elderly hay bỏ qua thuốc vào ngày nào?
     * 
     * @param elderlyId - ID của elderly
     * @param start - Ngày bắt đầu (ví dụ: 2024-01-01 00:00:00)
     * @param end - Ngày kết thúc (ví dụ: 2024-01-31 23:59:59)
     * 
     * @return List<MedicationHistory> trong khoảng [start, end]:
     *         [
     *           {
     *             "scheduledTime": "2024-01-15 08:00:00",
     *             "medicationName": "Paracetamol",
     *             "status": "TAKEN",
     *             "takenAt": "2024-01-15 08:05:00",
     *             "notes": null
     *           },
     *           {
     *             "scheduledTime": "2024-01-15 12:00:00",
     *             "medicationName": "Hypertension med",
     *             "status": "MISSED",
     *             "takenAt": null,
     *             "notes": null
     *           }
     *         ]
     * 
     * Database:
     *   SELECT * FROM medication_history h
     *   JOIN medication_schedules ms ON h.schedule_id = ms.id
     *   JOIN medications m ON ms.medication_id = m.id
     *   JOIN prescriptions p ON m.prescription_id = p.id
     *   WHERE p.elderly_id = ?
     *   AND h.scheduled_time BETWEEN ? AND ?
     *   ORDER BY h.scheduled_time DESC
     * 
     * Use Cases:
     *   - Caregiver generate report: "Lịch sử uống thuốc tháng 1"
     *   - Phát hiện: "Tuần này, elderly bỏ lỡ 3 lần"
     *   - Monitor compliance: Elderly có tuân thủ lịch uống không?
     * 
     * Date Range:
     *   - Day: start = 2024-01-15 00:00:00, end = 2024-01-15 23:59:59
     *   - Week: start = 2024-01-08 00:00:00, end = 2024-01-14 23:59:59
     *   - Month: start = 2024-01-01 00:00:00, end = 2024-01-31 23:59:59
     * 
     * @see #getHistoryBySchedule(Long, int) - Lấy lịch sử 1 schedule cụ thể
     */
    public List<MedicationHistory> getHistoryByElderly(Long elderlyId, LocalDateTime start, LocalDateTime end) {
        // Query lịch sử uống thuốc trong khoảng thời gian
        return historyRepository.findByMedicationSchedule_Medication_Prescription_Elderly_IdAndScheduledTimeBetween(
                elderlyId, start, end);
    }

    /**
     * Lấy lịch sử uống cho 1 medication schedule (CHỨC NĂNG 4)
     * 
     * Caregiver muốn xem: Medication schedule này, elderly đã uống bao lần?
     * Ví dụ: "Paracetamol lúc 8h hôm nay, hôm qua, và hôm kia: 3 lần"
     * 
     * @param scheduleId - ID của medication_schedule
     * @param limit - Số lượng records tối đa (ví dụ: 30 = 30 lần uống gần nhất)
     * 
     * @return List<MedicationHistory>:
     *         [
     *           {
     *             "scheduledTime": "2024-01-15 08:00:00",
     *             "status": "TAKEN",
     *             "takenAt": "2024-01-15 08:03:00"
     *           },
     *           {
     *             "scheduledTime": "2024-01-14 08:00:00",
     *             "status": "MISSED",
     *             "takenAt": null
     *           }
     *         ]
     * 
     * Database:
     *   SELECT * FROM medication_history
     *   WHERE schedule_id = ?
     *   ORDER BY scheduled_time DESC
     *   LIMIT 30
     * 
     * Use Case:
     *   - Chart/Graph: Hiển thị 30 ngày gần nhất của 1 medication
     *   - Trend analysis: Elderly hay bỏ lỡ thuốc này không?
     * 
     * Pagination:
     *   - First call: getHistoryBySchedule(100, 30) → 30 newest
     *   - Next page: getHistoryBySchedule(100, 60) → 60 newest (load more)
     * 
     * @see #getHistoryByElderly(Long, LocalDateTime, LocalDateTime) - Lấy tất cả lịch sử khoảng thời gian
     */
    public List<MedicationHistory> getHistoryBySchedule(Long scheduleId, int limit) {
        // Query lịch sử, sắp xếp mới nhất trước, limit {limit} records
        return historyRepository.findByMedicationScheduleIdOrderByScheduledTimeDesc(
                scheduleId, PageRequest.of(0, limit));
    }

    /**
     * Lấy integer config từ system_config table
     * 
     * Dùng để đọc cấu hình hệ thống (ví dụ: auto_mark_missed_timeout)
     * Có fallback default nếu config không tồn tại hoặc invalid
     * 
     * @param key - Config key (ví dụ: "med_auto_mark_missed_minutes")
     * @param defaultVal - Default value nếu config không tồn tại
     * 
     * @return Integer value từ config, hoặc defaultVal nếu không tìm thấy
     * 
     * Example:
     *   int timeout = getIntConfig("med_auto_mark_missed_minutes", 60);
     *   // Trả về: 60 (default) hoặc config value từ DB
     */
    private int getIntConfig(String key, int defaultVal) {
        try {
            // Query config từ DB
            return systemConfigRepository.findByConfigKey(key)
                    // Lấy configValue
                    .map(c -> c.getConfigValue())
                    // Trim whitespace
                    .map(String::trim)
                    // Filter empty values
                    .filter(v -> !v.isEmpty())
                    // Parse Integer
                    .map(Integer::parseInt)
                    // Fallback default nếu không tìm thấy
                    .orElse(defaultVal);
        } catch (Exception e) {
            // Nếu error → return default
            return defaultVal;
        }
    }

    /**
     * Utility: Ghép elderly ID + caregiver IDs thành 1 list
     * 
     * Dùng để gửi push notification cho elderly + caregivers cùng lúc
     * 
     * @param elderlyId - Elderly ID (có thể null)
     * @param caregiverIds - List caregiver IDs
     * 
     * @return List<Long> chứa elderly ID (nếu không null) + tất cả caregiver IDs
     * 
     * Example:
     *   Long elderlyId = 10;
     *   List<Long> caregiverIds = [5, 6, 7];
     *   List<Long> result = concat(elderlyId, caregiverIds);
     *   // result = [10, 5, 6, 7]
     */
    private static List<Long> concat(Long elderlyId, List<Long> caregiverIds) {
        // Tạo ArrayList
        java.util.ArrayList<Long> list = new java.util.ArrayList<>();
        // Thêm elderly ID (nếu không null)
        if (elderlyId != null) list.add(elderlyId);
        // Thêm tất cả caregiver IDs
        if (caregiverIds != null) list.addAll(caregiverIds);
        return list;
    }

    /**
     * Gửi WebSocket broadcast cho elderly + caregivers
     * 
     * Khi medication history update (TAKEN, SKIPPED, MISSED) → broadcast ngay
     * Elderly & caregiver(s) nhận realtime update
     * 
     * @param h - MedicationHistory object vừa update
     * 
     * WebSocket Topics:
     *   - /topic/med-history/{elderlyId} → Elderly subscribe
     *   - /topic/med-history/{caregiverId} → Caregiver(s) subscribe
     * 
     * Example:
     *   Elderly uống thuốc → confirmTaken() → broadcast()
     *   → messagingTemplate.convertAndSend("/topic/med-history/10", medicationHistoryDto)
     *   → Caregiver #5 nhận ngay (nếu subscribe)
     * 
     * Exception Handling:
     *   - Nếu broadcast fail (user offline) → bỏ qua
     */
    private void broadcast(MedicationHistory h) {
        try {
            // Validation: history & schedule phải tồn tại
            if (h == null || h.getMedicationSchedule() == null) return;
            // Lấy prescription & elderly
            var p = h.getMedicationSchedule().getMedication().getPrescription();
            // Validation: prescription & elderly phải tồn tại
            if (p == null || p.getElderly() == null) return;
            // Lấy elderly ID
            Long elderlyId = p.getElderly().getId();
            // Chuyển Entity → DTO (avoid exposing sensitive data)
            MedicationHistoryDto dto = MedicationHistoryDto.fromEntity(h);
            // Gửi WebSocket đến elderly: /topic/med-history/{elderlyId}
            messagingTemplate.convertAndSend("/topic/med-history/" + elderlyId, dto);
            // Gửi WebSocket đến tất cả caregivers: /topic/med-history/{caregiverId}
            elderlyCaregiverRepository.findByElderly(p.getElderly()).forEach(link ->
                    messagingTemplate.convertAndSend("/topic/med-history/" + link.getCaregiver().getId(), dto)
            );
        } catch (Exception ignored) {
            // Bỏ qua exception nếu WebSocket gửi fail
        }
    }
}
