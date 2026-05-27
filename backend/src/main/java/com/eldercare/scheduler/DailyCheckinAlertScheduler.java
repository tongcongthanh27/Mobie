package com.eldercare.scheduler;

import com.eldercare.model.SystemConfig;
import com.eldercare.model.User;
import com.eldercare.model.enums.AlertType;
import com.eldercare.model.enums.UserRole;
import com.eldercare.repository.CheckInRepository;
import com.eldercare.repository.SystemConfigRepository;
import com.eldercare.repository.UserRepository;
import com.eldercare.service.AlertService;
import com.eldercare.service.PushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * DailyCheckinAlertScheduler - Gửi cảnh báo khi elderly không check-in (Chức năng 7)
 * 
 * Mục đích:
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 *   - Chạy mỗi 10 phút: Kiểm tra elderly có check-in hôm nay không
 *   - Nếu quá deadline mà vẫn chưa check-in → Gửi cảnh báo
 * 
 * Execution Frequency:
 *   - @Scheduled(fixedDelay = 600_000) → Chạy mỗi 600 giây (10 phút)
 *   - Check từ deadline + grace period (ví dụ: 20:30) mới bắt đầu gửi alert
 * 
 * Configuration:
 *   - daily_checkin_alert_enabled: Enable/disable alert (default: true)
 *   - daily_checkin_deadline_time: Deadline để check-in hôm nay (default: "20:00")
 *   - daily_checkin_grace_minutes: Thêm bao lâu sau deadline mới gửi alert? (default: 30 phút)
 * 
 * Timing Example:
 *   - Deadline: 20:00, Grace: 30 phút → Alert sent after 20:30
 *   - Nếu bây giờ < 20:30 → Không gửi alert
 *   - Nếu bây giờ >= 20:30 + elderly chưa check-in hôm nay → Gửi alert
 * 
 * Flow:
 *   1. Check: Alert enable? Nếu không → return
 *   2. Parse deadline time (default: 20:00)
 *   3. Lấy grace period (default: 30 phút)
 *   4. Tính due time: deadline + grace period
 *   5. Nếu bây giờ < due time → return (chưa đến lúc gửi alert)
 *   6. Lấy tất cả ELDERLY users
 *   7. Với mỗi elderly:
 *      - Check: Có check-in hôm nay không?
 *      - Nếu không → Gửi alert + push notification
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DailyCheckinAlertScheduler {

    // Repository để đọc system config
    private final SystemConfigRepository systemConfigRepository;
    // Repository để lấy list of ELDERLY users
    private final UserRepository userRepository;
    // Repository để check: Elderly có check-in hôm nay không?
    private final CheckInRepository checkInRepository;
    // Service để create alerts
    private final AlertService alertService;
    // Service để gửi push notification
    private final PushService pushService;
    // Repository để tìm caregivers của elderly
    private final com.eldercare.repository.ElderlyCaregiverRepository elderlyCaregiverRepository;

    /**
     * Main scheduler tick - Chạy mỗi 10 phút (CHỨC NĂNG 7)
     * 
     * Workflow:
     *   1. Check: Deadline đã qua chưa? (deadline + grace period)
     *   2. Duyệt tất cả ELDERLY users
     *   3. Nếu chưa check-in hôm nay → Gửi alert + push
     * 
     * Alert Recipient:
     *   - Alert saved for caregiver(s): DB record in alerts table
     *   - Push sent to: elderly + caregivers (để notify tất cả mọi người)
     */
    @Scheduled(fixedDelay = 600_000)
    public void tick() {
        // Step 1: Check alert enabled
        // Nếu admin disable alert → return (không gửi alert)
        if (!getBoolConfig("daily_checkin_alert_enabled", true)) return;

        // Step 2: Parse deadline time
        // Default deadline = 20:00 (elderly nên check-in trước 20h tối)
        LocalTime deadline = parseTime(getConfig("daily_checkin_deadline_time").orElse("20:00"));
        // Step 3: Parse grace period (minutes)
        // Default = 30 phút (sau 20:00 thêm 30 phút = 20:30 mới gửi alert)
        int grace = getIntConfig("daily_checkin_grace_minutes", 30);
        // Lấy thời gian hiện tại
        LocalDateTime now = LocalDateTime.now();

        // Step 4: Tính due time
        // Ví dụ: 2024-01-15 20:00:00 + 30 phút = 2024-01-15 20:30:00
        LocalDate today = LocalDate.now();
        LocalDateTime due = today.atTime(deadline).plusMinutes(grace);
        // Step 5: Check if đã đến lúc gửi alert chưa
        // Nếu bây giờ < due time (20:30) → Chưa đến lúc, return
        if (now.isBefore(due)) return;

        // Step 6: Tính date range cho hôm nay
        LocalDateTime start = today.atStartOfDay();            // 2024-01-15 00:00:00
        LocalDateTime end = today.atTime(LocalTime.MAX);       // 2024-01-15 23:59:59

        // Step 7: Lấy tất cả ELDERLY users
        List<User> elderlyUsers = userRepository.findByRole(UserRole.ELDERLY);
        // Step 8: Duyệt từng elderly
        for (User elderly : elderlyUsers) {
            try {
                // Check: Elderly có check-in hôm nay không?
                // Query: SELECT * FROM check_ins WHERE elderly_id = ? AND checked_at BETWEEN start AND end LIMIT 1
                boolean hasCheckin = checkInRepository.findFirstByElderlyIdAndCheckedAtBetweenOrderByCheckedAtDesc(
                        elderly.getId(), start, end).isPresent();
                // Nếu đã check-in → skip (không gửi alert)
                if (hasCheckin) continue;

                // Step 9: Elderly chưa check-in → Gửi alert
                // Create alert: Lưu vào DB + broadcast WebSocket
                String title = "⚠ Chưa điểm danh hôm nay";
                String message = (elderly.getFullName() != null ? elderly.getFullName() : "Người cao tuổi")
                        + " chưa điểm danh hôm nay.";

                // Tạo alert (save to DB + WebSocket broadcast)
                alertService.createAlert(elderly.getId(), AlertType.NO_CHECKIN, title, message, null, null);

                // Step 10: Gửi push notification
                // Recipients: elderly + caregivers
                List<Long> caregiverIds = elderlyCaregiverRepository.findByElderly(elderly)
                        .stream().map(x -> x.getCaregiver().getId()).toList();
                List<Long> targets = new ArrayList<>();
                targets.add(elderly.getId());                   // Elderly nhận
                targets.addAll(caregiverIds);                   // Caregivers nhận
                // Gửi push
                pushService.sendToUsers(targets, title, message,
                        java.util.Map.of(
                            "type", "NO_CHECKIN",               // Type = no check-in
                            "elderlyId", elderly.getId()        // Elderly ID
                        ));
            } catch (Exception e) {
                // Log warning nếu fail, nhưng continue next elderly
                log.warn("daily checkin alert error: {}", e.getMessage());
            }
        }
    }

    /**
     * Lấy string config từ system_config table
     * 
     * @param key - Config key
     * 
     * @return Optional<String> - config value (trimmed), hoặc empty nếu không tìm thấy
     * 
     * Example:
     *   Optional<String> deadline = getConfig("daily_checkin_deadline_time");
     *   // Trả về: Optional["20:00"]
     */
    private java.util.Optional<String> getConfig(String key) {
        try {
            // Query config từ DB
            return systemConfigRepository.findByConfigKey(key)
                    // Lấy configValue
                    .map(SystemConfig::getConfigValue)
                    // Trim whitespace
                    .map(String::trim)
                    // Filter empty values
                    .filter(v -> !v.isEmpty());
        } catch (Exception e) {
            // Nếu error → return empty
            return java.util.Optional.empty();
        }
    }

    /**
     * Lấy boolean config từ system_config table
     * 
     * @param key - Config key (ví dụ: "daily_checkin_alert_enabled")
     * @param defaultVal - Default value nếu config không tồn tại
     * 
     * @return true nếu config = "true", "1", "yes" (case-insensitive)
     *         false nếu config = "false", "0", "no"
     *         defaultVal nếu không tìm thấy
     */
    private boolean getBoolConfig(String key, boolean defaultVal) {
        // Lấy config value
        return getConfig(key)
                // Parse boolean: "true", "1", "yes" → true, else → false
                .map(v -> v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("yes"))
                // Fallback default nếu không tìm thấy
                .orElse(defaultVal);
    }

    /**
     * Lấy integer config từ system_config table
     * 
     * @param key - Config key (ví dụ: "daily_checkin_grace_minutes")
     * @param defaultVal - Default value nếu config không tồn tại
     * 
     * @return Integer value từ config, hoặc defaultVal nếu không tìm thấy
     */
    private int getIntConfig(String key, int defaultVal) {
        try {
            // Lấy config, parse Integer, fallback default
            return getConfig(key).map(Integer::parseInt).orElse(defaultVal);
        } catch (Exception e) {
            // Nếu error → return default
            return defaultVal;
        }
    }

    /**
     * Parse HH:MM format thành LocalTime
     * 
     * @param hhmm - Time string format "HH:MM" (ví dụ: "20:00")
     * 
     * @return LocalTime (ví dụ: 20:00)
     *         Fallback: 20:00 nếu parse error
     * 
     * Example:
     *   LocalTime t = parseTime("20:00");
     *   // Trả về: LocalTime 20:00
     */
    private LocalTime parseTime(String hhmm) {
        try {
            // Parse LocalTime: Format "HH:MM" (length = 5)
            return LocalTime.parse(hhmm.trim().length() == 5 ? hhmm.trim() : "20:00");
        } catch (Exception e) {
            // Fallback: 20:00 nếu parse fail
            return LocalTime.of(20, 0);
        }
    }
}

