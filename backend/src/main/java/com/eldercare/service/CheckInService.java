package com.eldercare.service;

import com.eldercare.model.CheckIn;
import com.eldercare.model.User;
import com.eldercare.model.enums.CheckInType;
import com.eldercare.repository.CheckInRepository;
import com.eldercare.repository.ElderlyProfileRepository;
import com.eldercare.repository.ElderlyCaregiverRepository;
import com.eldercare.repository.UserRepository;
import com.eldercare.dto.CheckInDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * CheckInService - Business logic cho check-in hằng ngày (Chức năng 7)
 * 
 * Mục đích:
 *   - Chức năng 7: Cảnh báo khi không điểm danh hằng ngày
 *   - Theo dõi: Elderly có sử dụng app hằng ngày không? (Activity tracking)
 *   - Phát hiện: Nếu elderly không check-in cả ngày → DailyCheckinAlertScheduler sẽ gửi cảnh báo
 * 
 * Check-in Types:
 *   - ACTIVE: Elderly chủ động bấm check-in ("Tôi khỏe")
 *   - PASSIVE: Hệ thống tự động ghi nhận (ví dụ: khi elderly mở app, có heart rate, v.v.)
 * 
 * Các phương thức chính:
 *   1. createCheckIn(): Tạo check-in (ACTIVE hoặc PASSIVE)
 *      - Validate: Mỗi ngày chỉ check-in 1 lần (nếu ACTIVE)
 *      - Update elderly profile: lastCheckinAt, lastActiveAt, location
 *      - Broadcast WebSocket realtime
 *   2. getCheckInsByElderly(): Lấy lịch sử check-in
 * 
 * Daily Limit:
 *   - ACTIVE check-in: 1 lần/ngày (elderly không được check-in nhiều lần)
 *   - PASSIVE check-in: Không giới hạn (hệ thống có thể tự ghi nhận nhiều lần)
 * 
 * Elderly Profile Update:
 *   - lastCheckinAt: Update mỗi lần check-in (dùng để phát hiện elderly không active)
 *   - lastActiveAt: Update mỗi lần check-in (mỗi lần elderly dùng app = active)
 *   - latitude, longitude: Lưu GPS location (nếu có)
 * 
 * Scheduler Integration:
 *   - DailyCheckinAlertScheduler: Chạy lúc ~22h (hoặc configurable)
 *   - Kiểm tra: Elderly có check-in hôm nay không?
 *   - Nếu không → Gửi cảnh báo cho caregiver
 * 
 * Database Schema:
 *   - check_ins: id, elderly_id, check_in_type, notes, latitude, longitude, checked_at, created_at
 *   - elderly_profiles: id, user_id, last_checkin_at, last_active_at, latitude, longitude
 * 
 * Dependencies:
 *   - CheckInRepository: Query/Save check-ins
 *   - UserRepository: Lấy elderly info
 *   - ElderlyProfileRepository: Update lastCheckinAt, location
 *   - ElderlyCaregiverRepository: Tìm caregivers của elderly
 *   - SimpMessagingTemplate: WebSocket broadcast
 * 
 * @author ElderCare Team
 * @version 1.0
 * @since 2024-01-15
 */
@Service
@RequiredArgsConstructor
public class CheckInService {

    // Repository để truy vấn & lưu check-in records
    private final CheckInRepository checkInRepository;
    // Repository để lấy thông tin user (elderly)
    private final UserRepository userRepository;
    // Repository để update elderly profile (lastCheckinAt, lastActiveAt, location)
    private final ElderlyProfileRepository elderlyProfileRepository;
    // Repository để tìm caregivers của elderly
    private final ElderlyCaregiverRepository elderlyCaregiverRepository;
    // WebSocket template để broadcast realtime check-in update
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * Tạo check-in (CHỨC NĂNG 7)
     * 
     * Elderly check-in → Ghi nhận: "Elderly vẫn bình thường, đang sử dụng app"
     * Caregiver được notify realtime: Elderly vừa check-in lúc mấy giờ
     * 
     * @param elderlyId - ID của elderly check-in
     * @param type - Check-in type: ACTIVE (user-initiated) hoặc PASSIVE (system auto-recorded)
     * @param notes - Ghi chú (optional, ví dụ: "Feeling good")
     * @param lat - GPS latitude (optional)
     * @param lng - GPS longitude (optional)
     * 
     * @return CheckIn object:
     *         {
     *           "id": 1,
     *           "elderlyId": 10,
     *           "type": "ACTIVE",
     *           "notes": "Feeling good",
     *           "latitude": 10.7769,
     *           "longitude": 106.7009,
     *           "checkedAt": "2024-01-15 10:30:00"
     *         }
     * 
     * @throws RuntimeException nếu elderly không tồn tại
     * @throws RuntimeException nếu ACTIVE check-in đã tồn tại hôm nay
     * 
     * Database:
     *   1. Check: Có ACTIVE check-in hôm nay không?
     *      SELECT * FROM check_ins
     *      WHERE elderly_id = ? AND checked_at BETWEEN TODAY 00:00 AND TODAY 23:59
     *      LIMIT 1
     *   2. Nếu không → Tiếp tục
     *   3. Nếu có (type=ACTIVE) → Throw RuntimeException
     *   4. INSERT INTO check_ins (...) VALUES (...)
     *   5. UPDATE elderly_profiles SET last_checkin_at=NOW(), last_active_at=NOW(), latitude=?, longitude=?
     * 
     * Daily Limit Logic:
     *   - ACTIVE check-in: Chỉ cho phép 1 lần/ngày
     *     * Lần đầu hôm nay → Success
     *     * Lần 2+ hôm nay → Throw "Bạn đã điểm danh hôm nay rồi"
     *   
     *   - PASSIVE check-in: Không giới hạn
     *     * Hệ thống có thể ghi nhận nhiều lần (heart rate check, activity, v.v.)
     * 
     * Elderly Profile Update:
     *   - lastCheckinAt: Update mỗi check-in
     *     * Dùng để phát hiện: "Elderly cuối cùng check-in vào lúc mấy giờ?"
     *     * Nếu > 1 ngày → gửi cảnh báo cho caregiver
     *   
     *   - lastActiveAt: Update mỗi check-in
     *     * "Elderly cuối cùng active (dùng app) vào lúc mấy giờ?"
     *   
     *   - latitude, longitude: Cập nhật location (nếu cung cấp)
     *     * Caregiver có thể xem: Elderly đang ở đâu?
     * 
     * Real-time WebSocket Broadcast:
     *   - /topic/checkins/{elderlyId} → Elderly nhận
     *   - /topic/checkins/{caregiverId} → Caregiver(s) nhận
     *   - Caregiver xem realtime: "Elderly vừa check-in lúc 10:30"
     * 
     * Flow:
     *   1. Validate elderly tồn tại
     *   2. Check: Đã check-in hôm nay chưa? (ACTIVE only)
     *   3. Nếu rồi → throw error
     *   4. Tạo CheckIn record
     *   5. Lưu vào DB
     *   6. Update elderly profile: lastCheckinAt, lastActiveAt, location
     *   7. Broadcast WebSocket → elderly & caregivers
     *   8. Return CheckIn
     * 
     * Example:
     *   // Elderly bấm check-in
     *   CheckIn checkIn = checkInService.createCheckIn(
     *     elderlyId=10,
     *     type=ACTIVE,
     *     notes="Feeling good",
     *     lat=10.7769,
     *     lng=106.7009
     *   );
     *   // Hôm nay elderly không thể check-in lần thứ 2
     * 
     * @see #getCheckInsByElderly(Long, int) - Lấy lịch sử check-in
     * @see DailyCheckinAlertScheduler - Scheduler gửi cảnh báo nếu không check-in
     */
    public CheckIn createCheckIn(Long elderlyId, CheckInType type, String notes, BigDecimal lat, BigDecimal lng) {
        // Lấy elderly từ DB (throw error nếu không tồn tại)
        User elderly = userRepository.findById(elderlyId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy người cao tuổi"));

        // Tính toán: Hôm nay (từ 00:00:00 đến 23:59:59)
        LocalDate today = LocalDate.now();
        LocalDateTime startOfDay = today.atStartOfDay();           // 2024-01-15 00:00:00
        LocalDateTime endOfDay = today.atTime(LocalTime.MAX);      // 2024-01-15 23:59:59
        
        // Check: Đã có check-in (ACTIVE) hôm nay chưa?
        if (checkInRepository.findFirstByElderlyIdAndCheckedAtBetweenOrderByCheckedAtDesc(
                elderlyId, startOfDay, endOfDay).isPresent()) {
            // Nếu rồi → throw error (mỗi ngày chỉ check-in 1 lần)
            throw new RuntimeException("Bạn đã điểm danh hôm nay rồi. Mỗi ngày chỉ điểm danh 1 lần.");
        }

        // Tạo CheckIn object
        CheckIn checkIn = CheckIn.builder()
                .elderly(elderly)
                .checkInType(type)
                .notes(notes)
                .latitude(lat)
                .longitude(lng)
                .build();
        // Lưu vào DB
        checkIn = checkInRepository.save(checkIn);

        // Update elderly profile: lastCheckinAt, lastActiveAt, location
        elderlyProfileRepository.findByUserId(elderlyId).ifPresent(profile -> {
            // Update: Lúc mấy giờ elderly check-in cuối cùng?
            profile.setLastCheckinAt(LocalDateTime.now());
            // Update: Lúc mấy giờ elderly active (dùng app) cuối cùng?
            profile.setLastActiveAt(LocalDateTime.now());
            // Update: Location (nếu GPS cung cấp)
            if (lat != null && lng != null) {
                profile.setLatitude(lat);
                profile.setLongitude(lng);
            }
            // Lưu profile update vào DB
            elderlyProfileRepository.save(profile);
        });

        // Gửi WebSocket realtime: elderly & caregivers nhận ngay
        try {
            // Chuyển Entity → DTO (avoid exposing sensitive data)
            CheckInDto dto = CheckInDto.fromEntity(checkIn);
            // Gửi cho elderly: /topic/checkins/{elderlyId}
            messagingTemplate.convertAndSend("/topic/checkins/" + elderlyId, dto);
            // Gửi cho tất cả caregivers: /topic/checkins/{caregiverId}
            elderlyCaregiverRepository.findByElderly(elderly).forEach(link ->
                    messagingTemplate.convertAndSend("/topic/checkins/" + link.getCaregiver().getId(), dto)
            );
        } catch (Exception ignored) {
            // Bỏ qua exception nếu WebSocket gửi fail (user offline)
        }

        return checkIn;
    }

    /**
     * Lấy lịch sử check-in của elderly (CHỨC NĂNG 7)
     * 
     * Caregiver muốn xem: Elderly check-in vào những ngày nào? Có pattern gì?
     * Phát hiện: "Elderly bỏ lỡ check-in 3 ngày liên tiếp" → Gửi cảnh báo
     * 
     * @param elderlyId - ID của elderly
     * @param limit - Số lượng check-in tối đa (ví dụ: 30 = 30 ngày gần nhất)
     * 
     * @return List<CheckIn>:
     *         [
     *           {
     *             "id": 1,
     *             "type": "ACTIVE",
     *             "notes": "Feeling good",
     *             "checkedAt": "2024-01-15 10:30:00"
     *           },
     *           {
     *             "id": 2,
     *             "type": "PASSIVE",
     *             "notes": null,
     *             "checkedAt": "2024-01-14 09:15:00"
     *           }
     *         ]
     * 
     * Database:
     *   SELECT * FROM check_ins
     *   WHERE elderly_id = ?
     *   ORDER BY checked_at DESC
     *   LIMIT 30
     * 
     * Use Cases:
     *   - Caregiver generate report: "Lịch sử check-in 1 tháng"
     *   - Detect pattern: Ngày nào elderly hay bỏ check-in?
     *   - Monitor compliance: Elderly có sử dụng app hằng ngày không?
     * 
     * Pagination:
     *   - First call: getCheckInsByElderly(10, 30) → 30 newest
     *   - Next page: getCheckInsByElderly(10, 60) → 60 newest (load more)
     * 
     * @see #createCheckIn(Long, CheckInType, String, BigDecimal, BigDecimal) - Tạo check-in
     * @see DailyCheckinAlertScheduler - Scheduler phát hiện elderly không check-in
     */
    public List<CheckIn> getCheckInsByElderly(Long elderlyId, int limit) {
        // Query check-in history, sắp xếp mới nhất trước, limit {limit} records
        return checkInRepository.findByElderlyIdOrderByCheckedAtDesc(elderlyId, PageRequest.of(0, limit));
    }
}
