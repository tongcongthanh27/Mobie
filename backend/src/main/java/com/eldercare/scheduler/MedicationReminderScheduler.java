package com.eldercare.scheduler;

import com.eldercare.model.MedicationHistory;
import com.eldercare.model.MedicationSchedule;
import com.eldercare.model.SystemConfig;
import com.eldercare.model.User;
import com.eldercare.model.enums.MedicationHistoryStatus;
import com.eldercare.repository.ElderlyCaregiverRepository;
import com.eldercare.repository.MedicationHistoryRepository;
import com.eldercare.repository.MedicationScheduleRepository;
import com.eldercare.repository.SystemConfigRepository;
import com.eldercare.service.MedicationHistoryService;
import com.eldercare.service.PushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * MedicationReminderScheduler - Background scheduler gửi nhắc nhở uống thuốc (Chức năng 2)
 * 
 * Mục đích:
 *   - Chức năng 2: Thiết lập lịch uống thuốc + gửi nhắc nhở
 *   - Chạy mỗi phút: Kiểm tra medication schedule + gửi push notification
 * 
 * Execution Frequency:
 *   - @Scheduled(fixedDelay = 60_000) → Chạy mỗi 60 giây (1 phút)
 *   - fixedDelay = delay giữa 2 lần chạy (không phải cron pattern)
 * 
 * Main Responsibilities:
 *   1. auto-mark MISSED: Nếu medication quá deadline + vẫn PENDING → chuyển MISSED
 *   2. Send reminder: Khi đến giờ nhắc → gửi push notification cho elderly & caregivers
 * 
 * Configuration:
 *   - med_reminder_enabled: Enable/disable reminder (default: true)
 *   - med_reminder_default_minutes_before: Cách bao lâu trước giờ uống thì nhắc? (default: 15 phút)
 *   - med_auto_mark_missed_minutes: Quá deadline bao lâu thì mark MISSED? (default: 60 phút)
 * 
 * Database:
 *   - medication_schedules: Lấy danh sách active schedules
 *   - medication_history: Tạo/update reminder status
 *   - system_config: Đọc cấu hình
 * 
 * Timing Example:
 *   - Medication schedule: timeOfDay = 08:00, reminderMinutes = 15
 *   - Lúc 07:45 (08:00 - 15 phút): Scheduler gửi reminder
 *   - Elderly app receive: "Uống Paracetamol lúc 08:00"
 *   - Lúc 08:00: Elderly có 60 phút để confirm taken
 *   - Lúc 09:00 (08:00 + 60 phút): Nếu vẫn PENDING → auto mark MISSED
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MedicationReminderScheduler {

    // Repository để lấy medication schedules
    private final MedicationScheduleRepository scheduleRepository;
    // Repository để tạo/update medication history
    private final MedicationHistoryRepository historyRepository;
    // Repository để tìm caregivers của elderly
    private final ElderlyCaregiverRepository elderlyCaregiverRepository;
    // Repository để đọc system config
    private final SystemConfigRepository systemConfigRepository;
    // Service để gửi push notification
    private final PushService pushService;
    // Service để tự động mark MISSED
    private final MedicationHistoryService medicationHistoryService;

    /**
     * Main scheduler tick - Chạy mỗi phút (CHỨC NĂNG 2)
     * 
     * Workflow:
     *   1. Auto-mark MISSED: Kiểm tra pending records quá deadline
     *   2. Send reminders: Duyệt tất cả active schedules, check có đến giờ nhắc không
     *   3. Nếu đến giờ → Tạo medication history (PENDING) + gửi push notification
     * 
     * Execution:
     *   - Chạy mỗi 60 giây
     *   - Transactional: Đảm bảo atomicity
     *   - Error handling: Try-catch mỗi schedule để một schedule lỗi không ảnh hưởng schedule khác
     * 
     * Time Truncation:
     *   - LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
     *   - Ví dụ: 07:45:36 → 07:45:00
     *   - Dùng để so sánh: now == remindAt (minute-level precision)
     */
    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void tick() {
        // Lấy thời gian hiện tại, truncate đến phút (07:45:36 → 07:45:00)
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);

        // Step 1: Auto-mark MISSED
        // Kiểm tra: Có medication schedule nào quá deadline (>60 phút) + vẫn PENDING không?
        // Nếu có → tự động chuyển MISSED + gửi push notification
        try {
            medicationHistoryService.autoMarkMissed(now);
        } catch (Exception e) {
            // Log warning nếu fail, nhưng không stop scheduler
            log.warn("autoMarkMissed: {}", e.getMessage());
        }

        // Step 2: Check reminder enabled
        // Nếu admin disable reminder → bỏ qua toàn bộ reminder logic
        if (!getBoolConfig("med_reminder_enabled", true)) return;

        // Lấy default: Cách bao lâu trước giờ uống thì nhắc? (default: 15 phút)
        int defaultBefore = getIntConfig("med_reminder_default_minutes_before", 15);
        // Lấy tất cả active medication schedules
        List<MedicationSchedule> schedules = scheduleRepository.findByIsActiveTrue();

        // Step 3: Duyệt từng schedule
        for (MedicationSchedule s : schedules) {
            try {
                // Lấy elderly từ schedule
                User elderly = s.getMedication().getPrescription().getElderly();
                // Validate: elderly phải tồn tại
                if (elderly == null) continue;

                // Step 4: Check prescription date range
                // Prescription có thể có startDate/endDate (ví dụ: chỉ uống từ 2024-01-01 đến 2024-01-31)
                var p = s.getMedication().getPrescription();
                LocalDate today = LocalDate.now();
                // Nếu hôm nay < startDate → skip (prescription chưa bắt đầu)
                if (p.getStartDate() != null && today.isBefore(p.getStartDate())) continue;
                // Nếu hôm nay > endDate → skip (prescription đã kết thúc)
                if (p.getEndDate() != null && today.isAfter(p.getEndDate())) continue;

                // Step 5: Lấy reminder minutes
                // Mỗi schedule có thể có custom reminderMinutes, hoặc dùng default
                int before = s.getReminderMinutesBefore() != null ? s.getReminderMinutesBefore() : defaultBefore;
                // Nếu negative → set 0 (nhắc vào đúng giờ)
                if (before < 0) before = 0;

                // Step 6: Tính reminder time
                // timeOfDay = 08:00, before = 15 → remindAt = 07:45
                LocalTime timeOfDay = s.getTimeOfDay();
                if (timeOfDay == null) continue;
                // Tính scheduledTime (ví dụ: 2024-01-15 08:00:00)
                LocalDateTime scheduledTime = today.atTime(timeOfDay).truncatedTo(ChronoUnit.MINUTES);
                // Tính remindAt (ví dụ: 2024-01-15 07:45:00)
                LocalDateTime remindAt = scheduledTime.minusMinutes(before).truncatedTo(ChronoUnit.MINUTES);

                // Step 7: Check if now == remindAt
                // Nếu bây giờ không phải lúc nhắc → skip
                if (!now.equals(remindAt)) continue;

                // Step 8: Tạo/lấy medication history
                // Kiểm tra: Có medication_history (schedule_id + scheduled_time) chưa?
                MedicationHistory h = historyRepository.findByMedicationScheduleIdAndScheduledTime(s.getId(), scheduledTime)
                        .orElse(MedicationHistory.builder()
                                .medicationSchedule(s)
                                .scheduledTime(scheduledTime)
                                .status(MedicationHistoryStatus.PENDING)
                                .build());

                // Step 9: Double-check status
                // Nếu status không phải PENDING (đã TAKEN/SKIPPED/MISSED) → skip
                if (h.getStatus() != MedicationHistoryStatus.PENDING) continue;
                // Nếu đã gửi reminder trước đó → skip (không gửi 2 lần)
                if (h.getRemindedAt() != null) continue;

                // Step 10: Mark as reminded + save
                // Ghi nhận: Đã gửi reminder
                h.setRemindedAt(LocalDateTime.now());
                // Lưu vào DB
                historyRepository.save(h);

                // Step 11: Prepare push notification
                // Lấy medication name
                String medName = s.getMedication().getName();
                // Title
                String title = "💊 Nhắc uống thuốc";
                // Body: "{elderly name} cần uống {med} lúc {time}"
                String body = (elderly.getFullName() != null ? elderly.getFullName() : "Người cao tuổi") +
                        " cần uống: " + medName + " lúc " + timeOfDay.toString().substring(0, 5);

                // Step 12: Lấy danh sách caregivers
                List<Long> caregiverIds = elderlyCaregiverRepository.findByElderly(elderly)
                        .stream().map(x -> x.getCaregiver().getId()).toList();

                // Step 13: Gửi push notification
                // Recipients: elderly + caregivers
                List<Long> targets = new ArrayList<>();
                targets.add(elderly.getId());                  // Elderly nhận reminder
                targets.addAll(caregiverIds);                  // Caregivers nhận thông báo
                // Gửi push notification với metadata
                pushService.sendToUsers(targets, title, body,
                        java.util.Map.of(
                            "type", "MED_REMINDER",              // Type = medication reminder
                            "elderlyId", elderly.getId(),        // Elderly ID
                            "scheduleId", s.getId()              // Schedule ID (để confirm later)
                        ));
            } catch (Exception e) {
                // Log warning nếu schedule này fail, nhưng continue next schedule
                log.warn("Reminder error: {}", e.getMessage());
            }
        }
    }

    /**
     * Lấy boolean config từ system_config table
     * 
     * @param key - Config key (ví dụ: "med_reminder_enabled")
     * @param defaultVal - Default value nếu config không tồn tại
     * 
     * @return true nếu config = "true", "1", "yes" (case-insensitive)
     *         false nếu config = "false", "0", "no"
     *         defaultVal nếu không tìm thấy hoặc error
     * 
     * Example:
     *   boolean enabled = getBoolConfig("med_reminder_enabled", true);
     *   // Trả về: true (default) hoặc config value từ DB
     */
    private boolean getBoolConfig(String key, boolean defaultVal) {
        try {
            // Query config từ DB
            return systemConfigRepository.findByConfigKey(key)
                    // Lấy configValue
                    .map(SystemConfig::getConfigValue)
                    // Trim whitespace
                    .map(String::trim)
                    // Filter empty values
                    .filter(v -> !v.isEmpty())
                    // Parse boolean: "true", "1", "yes" → true, else → false
                    .map(v -> v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("yes"))
                    // Fallback default nếu không tìm thấy
                    .orElse(defaultVal);
        } catch (Exception e) {
            // Nếu error → return default
            return defaultVal;
        }
    }

    /**
     * Lấy integer config từ system_config table
     * 
     * @param key - Config key (ví dụ: "med_reminder_default_minutes_before")
     * @param defaultVal - Default value nếu config không tồn tại
     * 
     * @return Integer value từ config, hoặc defaultVal nếu không tìm thấy
     * 
     * Example:
     *   int minutes = getIntConfig("med_reminder_default_minutes_before", 15);
     *   // Trả về: 15 (default) hoặc config value từ DB
     */
    private int getIntConfig(String key, int defaultVal) {
        try {
            // Query config từ DB
            return systemConfigRepository.findByConfigKey(key)
                    // Lấy configValue
                    .map(SystemConfig::getConfigValue)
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
}

