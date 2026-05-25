# 📋 BÁOCÁO - CÁC FILE LIÊN QUAN ĐẾN CÁC CHỨC NĂNG

**Dự án:** ElderCare Mobile App  
**Ngày:** 2026-05-26  
**Mục đích:** Ghi chép các file code liên quan đến từng chức năng cho báo cáo bài tập lớn cuối kì

---

## 1️⃣ QUẢN LÝ ĐƠN THUỐC (CRUD)

### Mô tả chức năng:
Cho phép người giám hộ tạo, xem, sửa, xóa đơn thuốc cho người cao tuổi. Bao gồm: thêm thuốc, định liều lượng, ghi chú hướng dẫn.

### File Backend (Java Spring Boot):

**1. Controller - API Endpoints**
```
📁 backend/src/main/java/com/eldercare/controller/
   └─ PrescriptionController.java
      • GET /prescriptions/{id} - Lấy chi tiết đơn thuốc
      • GET /prescriptions/elderly/{elderlyId} - Lấy tất cả đơn của một người
      • POST /prescriptions - Tạo đơn thuốc mới
      • PUT /prescriptions/{id} - Sửa thông tin đơn thuốc
      • DELETE /prescriptions/{id} - Xóa đơn thuốc
      • POST /prescriptions/{id}/medications - Thêm thuốc vào đơn
      • PUT /prescriptions/medications/{medicationId} - Sửa thông tin thuốc
      • DELETE /prescriptions/medications/{medicationId} - Xóa thuốc khỏi đơn
```

**2. Service - Business Logic**
```
📁 backend/src/main/java/com/eldercare/service/
   └─ PrescriptionService.java
      • getPrescriptionById(Long id) - Tìm đơn thuốc theo ID
      • getPrescriptionsByElderly(Long elderlyId) - Lấy danh sách đơn của người
      • createPrescription(PrescriptionDto dto) - Thêm đơn thuốc mới
      • updatePrescription(Long id, PrescriptionDto dto) - Cập nhật đơn
      • deletePrescription(Long id) - Xóa đơn
      • addMedicationToPrescription() - Thêm thuốc vào đơn
      • updateMedication() - Sửa thuốc
      • deleteMedication() - Xóa thuốc
```

**3. Model/Entity - Cấu trúc dữ liệu**
```
📁 backend/src/main/java/com/eldercare/model/
   ├─ Prescription.java
   │  Fields: id, elderly_id, title, doctor_name, notes, start_date, end_date, created_by, timestamps
   │
   ├─ Medication.java
   │  Fields: id, prescription_id, name, dosage, unit, quantity, instructions
   │
   └─ MedicationSchedule.java (Lịch uống - xem chức năng 2)
      Fields: id, medication_id, time_of_day, day_of_week, is_active, reminder_minutes_before
```

**4. Repository - Truy vấn Database**
```
📁 backend/src/main/java/com/eldercare/repository/
   ├─ PrescriptionRepository.java
   │  • findById(Long id)
   │  • findByElderlyId(Long elderlyId)
   │  • save(), delete()
   │
   ├─ MedicationRepository.java
   │  • findByPrescriptionId(Long prescriptionId)
   │  • findById(Long id)
   │  • save(), delete()
   │
   └─ MedicationScheduleRepository.java (Xem chức năng 2)
```

**5. DTO - Data Transfer Object**
```
📁 backend/src/main/java/com/eldercare/dto/
   ├─ PrescriptionDto.java
   │  Fields: id, elderly_id, title, doctor_name, notes, start_date, end_date
   │  Chứa nested: List<MedicationDto> medications
   │
   ├─ MedicationDto.java
   │  Fields: id, name, dosage, unit, quantity, instructions
   │  Chứa nested: List<MedicationScheduleDto> schedules
   │
   └─ MedicationScheduleDto.java (Xem chức năng 2)
      Fields: id, time_of_day, day_of_week, reminder_minutes_before
```

### File Frontend (React Native):

**1. API Wrapper - Gọi API từ backend**
```
📁 frontend/src/api/
   └─ prescriptions.js
      • getPrescriptionById(id) - GET API
      • getPrescriptionsByElderly(elderlyId, page, size) - GET API có phân trang
      • createPrescription(data) - POST API tạo mới
      • updatePrescription(id, data) - PUT API sửa
      • deletePrescription(id) - DELETE API xóa
      • addMedication(prescriptionId, medicationData) - POST thêm thuốc
      • updateMedication(medicationId, data) - PUT sửa thuốc
      • deleteMedication(medicationId) - DELETE xóa thuốc
```

**2. Screens - Màn hình hiển thị**
```
📁 frontend/src/screens/
   ├─ PrescriptionsScreen.js
   │  • Hiển thị danh sách đơn thuốc
   │  • Pull-to-refresh cập nhật
   │  • Phân trang tải thêm
   │  • Swipe để xóa
   │  • FAB button để thêm mới
   │
   ├─ AddPrescriptionScreen.js
   │  • Form tạo đơn thuốc mới
   │  • Input: Tên đơn, tên bác sĩ, ghi chú, ngày bắt đầu, ngày kết thúc
   │  • Add medications (nhập tên thuốc, liều lượng, hướng dẫn)
   │  • Save button gửi POST request
   │
   ├─ EditPrescriptionScreen.js
   │  • Load dữ liệu đơn cũ
   │  • Edit các trường
   │  • Add/Edit/Delete thuốc
   │  • Save gửi PUT request
   │
   └─ PrescriptionDetailScreen.js
      • Xem chi tiết đơn thuốc
      • Expandable medication details
      • Edit & Delete buttons
```

### Database (MySQL):

```
📁 database/schema.sql
   └─ Bảng: prescriptions
      Columns: id, elderly_id, title, doctor_name, notes, start_date, end_date, created_by, created_at, updated_at
      FK: elderly_id → users.id, created_by → users.id
      
   └─ Bảng: medications
      Columns: id, prescription_id, name, dosage, unit, quantity, instructions
      FK: prescription_id → prescriptions.id (CASCADE DELETE)
      
   └─ Bảng: medication_schedules (Xem chức năng 2)
      Columns: id, medication_id, time_of_day, day_of_week, is_active, reminder_minutes_before
      FK: medication_id → medications.id
```

---

## 2️⃣ THIẾT LẬP LỊCH UỐNG THUỐC

### Mô tả chức năng:
Xác định thời gian cụ thể và ngày trong tuần để uống từng loại thuốc. Ví dụ: Aspirin 09:00 AM hàng ngày, Vitamin 14:00 PM hôm thứ 2, 4, 6.

### File Backend:

```
📁 backend/src/main/java/com/eldercare/
   └─ controller/PrescriptionController.java
      • POST /prescriptions/{prescriptionId}/medications/{medicationId}/schedules
        - Thêm lịch uống cho thuốc
        - Body: {timeOfDay: "09:00", dayOfWeek: "MON,WED,FRI", reminderMinutesBefore: 15}
      
      • PUT /prescriptions/schedules/{scheduleId}
        - Cập nhật lịch uống
        - Body: {timeOfDay, dayOfWeek, isActive, reminderMinutesBefore}
      
      • DELETE /prescriptions/schedules/{scheduleId}
        - Xóa lịch uống
   
   └─ service/PrescriptionService.java
      • addSchedule(Long medicationId, MedicationScheduleDto dto)
        - Validate input: timeOfDay format, dayOfWeek valid
        - Create MedicationSchedule entity
        - Save DB
        - Return DTO
      
      • updateSchedule(Long scheduleId, MedicationScheduleDto dto)
        - Update schedule fields
        - Handle activate/deactivate flag
      
      • deleteSchedule(Long scheduleId)
        - Delete schedule
        - Cascade delete related medication_history records
   
   └─ model/MedicationSchedule.java
      Fields:
        - id: Long
        - medication_id: Long (FK)
        - time_of_day: Time (HH:MM format)
        - day_of_week: String (ALL, MON, TUE, WED, THU, FRI, SAT, SUN)
        - is_active: Boolean
        - reminder_minutes_before: Int (0-30 phút nhắc nhở)
        - created_at: Timestamp
```

### File Frontend:

```
📁 frontend/src/
   ├─ api/prescriptions.js
   │  • addSchedule(medicationId, scheduleData)
   │  • updateSchedule(scheduleId, data)
   │  • deleteSchedule(scheduleId)
   │
   ├─ screens/AddPrescriptionScreen.js
   │  "Section 3: Medication Schedules"
   │  └─ Cho mỗi thuốc:
   │     • TimePicker: Chọn giờ uống (HH:MM)
   │     • MultiSelect: Chọn ngày trong tuần
   │     • Slider: Chọn nhắc nhở (0-30 phút)
   │     • Add/Delete schedule buttons
   │
   └─ screens/EditPrescriptionScreen.js
      └─ Edit/Delete schedules của thuốc hiện có
```

### Database:

```
📁 database/schema.sql
   └─ Bảng: medication_schedules
      Columns: id, medication_id, time_of_day, day_of_week, is_active, reminder_minutes_before, created_at
      FK: medication_id → medications.id
      Index: medication_id, is_active
      
      Ví dụ dữ liệu:
      id=1, med_id=10, time_of_day=09:00, day_of_week=ALL, is_active=1, reminder=15
      (Aspirin uống 09:00 sáng hàng ngày, nhắc 15 phút trước)
```

---

## 3️⃣ XÁC NHẬN ĐÃ UỐNG THUỐC

### Mô tả chức năng:
Người cao tuổi nhấn nút "Xác nhận" khi đã uống thuốc. Nút "Bỏ qua" nếu không uống. Hệ thống ghi nhận trạng thái và thông báo cho người giám hộ qua WebSocket real-time.

### File Backend:

```
📁 backend/src/main/java/com/eldercare/
   └─ controller/MedicationHistoryController.java
      • POST /medication-history/confirm
        - Body: {scheduleId, takenAt: "2024-01-15T09:30:00Z"}
        - Response: {id, status: "TAKEN", takenAt, ...}
        - Side effect: Broadcast realtime via WebSocket
      
      • POST /medication-history/skip
        - Body: {scheduleId, notes: "Quên đem theo"}
        - Response: {id, status: "SKIPPED", notes, ...}
        - Side effect: Broadcast realtime
   
   └─ service/MedicationHistoryService.java
      • MedicationHistory confirmTaken(Long scheduleId, Timestamp takenAt)
        - Tìm MedicationSchedule
        - Create/Update MedicationHistory record
        - Set status = TAKEN, takenAt = timestamp
        - Save DB
        - Broadcast realtime: websocketService.notifyUpdate(...)
        - Send push notification to caregivers
        - Return DTO
      
      • MedicationHistory skip(Long scheduleId, String notes)
        - Similar to confirmTaken but status = SKIPPED
        - Store skip reason in notes
        - May trigger alert nếu critical medication
   
   └─ model/MedicationHistory.java
      Fields:
        - id: Long
        - medication_schedule_id: Long (FK)
        - scheduled_time: Timestamp (ngày giờ dự kiến uống)
        - taken_at: Timestamp (nullable - ngày giờ thực tế uống)
        - reminded_at: Timestamp (nullable - khi gửi nhắc nhở)
        - status: Enum (PENDING, TAKEN, SKIPPED, MISSED)
        - notes: Text (ghi chú)
        - created_at: Timestamp
   
   └─ service/WebSocketService.java
      • broadcastMedicationStatusUpdate(MedicationHistory record)
        - Send to topic: /topic/medication-history/{elderlyId}
        - Notify all caregivers real-time
```

### File Frontend:

```
📁 frontend/src/
   ├─ api/medicationHistory.js
   │  • confirmTaken(scheduleId, takenAt)
   │    - POST /api/medication-history/confirm
   │    - Return: {id, status, takenAt, ...}
   │  
   │  • skip(scheduleId, notes)
   │    - POST /api/medication-history/skip
   │    - Return: {id, status, notes, ...}
   │
   ├─ screens/ElderlyHomeScreen.js ⭐ CORE SCREEN
   │  └─ "Today's Medications" section
   │     ├─ Hiển thị danh sách thuốc hôm nay
   │     │  └─ Mỗi item:
   │     │     • Giờ uống + Tên thuốc + Liều lượng
   │     │     • Status icon: ✓ TAKEN, ⏭️ SKIPPED, ⏰ PENDING, ❌ MISSED
   │     │     • If PENDING: "Confirm Taken" button → onConfirmTaken()
   │     │     • If PENDING: "Skip" button → onSkip()
   │     │
   │     └─ onConfirmTaken(scheduleId)
   │        1. Show loading spinner
   │        2. Call: medicationHistoryApi.confirmTaken(scheduleId, now)
   │        3. Update UI optimistically (show ✓)
   │        4. On success: green toast "Xác nhận uống ✓"
   │        5. On error: revert UI, show error toast
   │        6. Broadcast realtime → caregiver thấy ngay
   │
   │     └─ onSkip(scheduleId)
   │        1. Show modal: "Tại sao bạn bỏ qua?"
   │        2. Radio options: "Quên", "Tác dụng phụ", "Hết thuốc", etc.
   │        3. Optional notes textarea
   │        4. Call: medicationHistoryApi.skip(scheduleId, reason)
   │        5. Update UI
   │        6. Show success
   │
   ├─ hooks/useWebSocket.js
   │  • Subscribe to: /topic/medication-history/{elderlyId}
   │  • On message: Update local state, re-render
   │  • Cleanup on unmount
   │
   └─ screens/ElderlyDetailScreen.js
      "Tab 2: Today's Medications" (for caregiver viewing)
      └─ Caregiver có thể confirm on behalf of elderly
         • "Mark as Taken" button → confirmTaken()
```

### Database:

```
📁 database/schema.sql
   └─ Bảng: medication_history
      Columns: 
        - id, medication_schedule_id (FK), scheduled_time, taken_at, reminded_at, 
        - status (PENDING/TAKEN/SKIPPED/MISSED), notes, created_at
      FK: medication_schedule_id → medication_schedules.id
      Index: medication_schedule_id, scheduled_time, status
      
      Ví dụ:
      id=100, sched_id=5, sched_time=2024-01-15 09:00, taken_at=2024-01-15 09:15, 
      status=TAKEN, notes=NULL
      
      (Người cao tuổi uống vào 09:15, dự kiến 09:00)
```

---

## 4️⃣ GHI NHẬN LỊCH SỬ UỐNG THUỐC

### Mô tả chức năng:
Theo dõi lịch sử tất cả các lần uống/bỏ qua thuốc. Hiển thị thống kê: uống đúng % bao nhiêu, bỏ qua bao nhiêu, lỡ uống bao nhiêu. Dùng cho báo cáo tuân thủ điều trị.

### File Backend:

```
📁 backend/src/main/java/com/eldercare/
   └─ controller/MedicationHistoryController.java
      • GET /medication-history/elderly/{elderlyId}
        - Query params: ?startDate=2024-01-01&endDate=2024-01-31&page=0&size=50
        - Response: {content: [...], totalElements, totalPages}
        - Paginated list của medication_history
   
   └─ service/MedicationHistoryService.java
      • getHistoryByElderly(Long elderlyId, LocalDate startDate, LocalDate endDate, Pageable pageable)
        - Query medication_history by date range
        - Join with medications for name, dosage
        - Order by scheduled_time DESC
        - Return paginated DTOs
      
      • getHistoryBySchedule(Long scheduleId, int days)
        - Get last N days của specific schedule
        - Used for daily reminder tracking
      
      • getStatsByElderly(Long elderlyId, LocalDate date)
        - Calculate compliance stats
        - Total scheduled, taken count, skipped count, missed count
        - Return percentages
      
      • autoMarkMissed()
        - Called by scheduler every 60 seconds
        - Query PENDING records where scheduled_time + 3 hours < now
        - Set status = MISSED
        - Trigger alert if critical medication
        - Broadcast realtime
        - Log: "Auto-marked 5 medications as MISSED"
   
   └─ scheduler/MedicationReminderScheduler.java
      @Scheduled(fixedRate = 60000) // Every 60 seconds
      
      • generateDailySchedules()
        - Run daily at 00:01 AM
        - For each active medication schedule:
          └─ Create MedicationHistory(status=PENDING) for today
      
      • autoMarkMissed() (as above)
      
      • cleanupOldRecords()
        - Run daily at 02:00 AM
        - Delete medication_history records older than 1 year
```

### File Frontend:

```
📁 frontend/src/
   ├─ api/medicationHistory.js
   │  • getHistoryByElderly(elderlyId, page, size, startDate, endDate)
   │    - GET /api/medication-history/elderly/{elderlyId}
   │    - Query params: startDate, endDate, page, size
   │    - Return: paginated list
   │  
   │  • getStatsByElderly(elderlyId, days)
   │    - GET /api/medication-history/stats?days=30
   │    - Return: {totalSchedules, takenCount, skippedCount, missedCount}
   │
   ├─ screens/ElderlyHomeScreen.js
   │  └─ "Recent History" section
   │     • Show last 5 taken/skipped medications
   │     • Date + time + status + notes
   │     • Tap to expand details
   │
   └─ screens/ElderlyDetailScreen.js
      └─ "Tab 3: Medication History"
         ├─ Date range picker
         │  • Start date & end date input
         │  • Search period
         │
         ├─ Summary stats
         │  • Total scheduled: 45
         │  • Taken: 43 (96%)
         │  • Skipped: 2 (4%)
         │  • Missed: 0 (0%)
         │
         ├─ Detailed list
         │  • FlatList of medication_history
         │  • Each row: Date | Time | Med Name | Status badge | Notes
         │  • Pull-to-refresh
         │  • Pagination
         │
         └─ Export button
            • Export to PDF/CSV
            • Download for reporting
```

### Database:

```
📁 database/schema.sql
   └─ Bảng: medication_history (same as function 3)
      Columns: id, medication_schedule_id, scheduled_time, taken_at, reminded_at, status, notes, created_at
      Index: 
        - idx_med_schedule_id
        - idx_scheduled_time
        - idx_status
        
      Queries tối ưu:
      - SELECT * FROM medication_history 
        WHERE scheduled_time BETWEEN @start AND @end 
        AND medication_id IN (SELECT id FROM medications WHERE prescription_id = @prescrip_id)
        ORDER BY scheduled_time DESC
        LIMIT 50 OFFSET 0;
```

---

## 5️⃣ GỬI CẢNH BÁO KHẨN CẤP ĐẾN NGƯỜI GIÁM HỘ (SOS)

### Mô tả chức năng:
Người cao tuổi nhấn nút SOS → tức thì thông báo cho tất cả người giám hộ. Gửi push notification + WebSocket realtime.

### File Backend:

```
📁 backend/src/main/java/com/eldercare/
   └─ controller/AlertController.java
      • POST /alerts/sos
        - Body: {elderlyId, latitude, longitude, notes}
        - Response: {id, type: "SOS", lat, lng, title, message, ...}
        - Side effects: Create alert, send push, broadcast realtime
      
      • GET /alerts/caregiver/{caregiverId}
        - Query params: ?limit=50&offset=0
        - Response: {alerts: [...], total}
        - Get all alerts for caregiver's elderly
      
      • PUT /alerts/{id}/read
        - Body: {}
        - Response: {id, isRead: true}
        - Mark alert as read
      
      • DELETE /alerts/{id}
        - Delete alert
   
   └─ service/AlertService.java
      • createSosAlert(Long elderlyId, BigDecimal lat, BigDecimal lng, String notes)
        1. Find elderly user
        2. Query ElderlyCaregiverRepository to get all linked caregivers
        3. For EACH caregiver:
           └─ Create Alert entity:
              - elderly_id = elderlyId
              - caregiver_id = caregiverId
              - type = "SOS"
              - title = "🆘 SOS Alert from [ElderlysName]"
              - message = notes or default
              - latitude = lat
              - longitude = lng
              - is_read = false
              - created_at = now
        4. Save all to DB
        5. Send push notifications: pushService.sendSosAlert(...)
        6. Broadcast realtime: websocketService.broadcastAlert(...)
        7. Log: "SOS alert sent to 2 caregivers for elderly #123"
        8. Return Alert DTO
      
      • getAlertsByCaregiver(Long caregiverId, int limit, int offset)
        - Query Alert where caregiver_id = ? 
        - Order by created_at DESC
        - Pagination
        - Return DTOs
      
      • markAsRead(Long alertId, Long caregiverId)
        - Verify caregiver has access
        - Set is_read = true
        - Save
        - Broadcast realtime
        - Return DTO
   
   └─ service/PushService.java
      • sendPushNotification(Long userId, String title, String body, Map<String, String> data)
        - Get user's device tokens from DeviceTokenRepository
        - For each token:
          └─ Build Expo push request:
             {
               to: "ExponentPushToken[...]",
               sound: "default",
               title: title,
               body: body,
               data: data,
               badge: 1,
               priority: "high" (for SOS)
             }
        - POST to https://exp.host/--/api/v2/push/send
        - Handle response & retry on failure
      
      • sendSosAlert(Long userId, AlertDto alertDto)
        - Call sendPushNotification with:
          - title = "🆘 SOS Alert!"
          - body = alertDto.getMessage()
          - data = {alertId, lat, lng, elderlyName, ...}
          - priority = "high"
          - Optional: Make sound even if muted
      
      • registerDeviceToken(Long userId, String token, String deviceInfo)
        - Check if token already exists
        - If exists: update lastSeenAt
        - If not: create new DeviceToken record
      
      • cleanupExpiredTokens()
        - Run daily
        - Delete tokens not seen in 30 days
   
   └─ model/Alert.java
      Fields:
        - id: Long
        - elderly_id: Long (FK)
        - caregiver_id: Long (FK)
        - alert_type: Enum (SOS, MISSED_MEDICATION, NO_CHECKIN, INACTIVE, OTHER)
        - title: String
        - message: Text
        - latitude: BigDecimal(10, 8) (nullable)
        - longitude: BigDecimal(11, 8) (nullable)
        - is_read: Boolean (default FALSE)
        - created_at: Timestamp
      
      Index: caregiver_id, created_at, alert_type
   
   └─ model/DeviceToken.java
      Fields:
        - id: Long
        - user_id: Long (FK)
        - token: String (Expo push token)
        - device_info: String (device identifier)
        - last_seen_at: Timestamp
        - revoked_at: Timestamp (nullable)
        - created_at: Timestamp
   
   └─ model/AlertType.java (Enum)
      Values:
        - SOS: Khẩn cấp nhất
        - MISSED_MEDICATION: Quên uống thuốc quan trọng
        - NO_CHECKIN: Chưa điểm danh
        - INACTIVE: Không hoạt động > N giờ
        - OTHER: Khác
   
   └─ service/WebSocketService.java
      • broadcastAlert(AlertDto alert)
        - Send to /topic/alerts/{caregiverId}
        - All connected caregivers receive realtime update
        - Optional: Play alert sound on client
```

### File Frontend:

```
📁 frontend/src/
   ├─ api/alerts.js
   │  • sendSos(elderlyId, lat, lng, notes)
   │    - POST /api/alerts/sos
   │    - Body: {elderlyId, latitude: lat, longitude: lng, notes}
   │    - Return: Alert object with GPS
   │  
   │  • getAlertsByCaregiver(caregiverId, limit, offset)
   │    - GET /api/alerts/caregiver/{caregiverId}
   │    - Query params: ?limit=50&offset=0
   │    - Return: paginated alerts
   │  
   │  • markAsRead(alertId)
   │    - PUT /api/alerts/{alertId}/read
   │  
   │  • deleteAlert(alertId)
   │    - DELETE /api/alerts/{alertId}
   │
   ├─ screens/ElderlyHomeScreen.js ⭐ CORE SCREEN
   │  └─ "Emergency" section
   │     ├─ SOS Button (large red circular button)
   │     │  └─ onSOS()
   │     │     1. Show confirmation modal: "Gửi cảnh báo khẩn cấp?"
   │     │     2. Request location permission
   │     │     3. Get GPS: location.getCurrentPositionAsync()
   │     │     4. Show loading: "Đang gọi cứu cấp..."
   │     │     5. Call: alertsApi.sendSos(elderlyId, lat, lng, notes)
   │     │     6. On success: Show "Help is on the way! ✓" message
   │     │     7. On error: Show error, allow retry
   │     │     8. Fallback: Send SOS even without GPS if location fails
   │     │
   │     └─ With animations:
   │        • Pulse animation on button
   │        • Sliding animation on modal
   │        • Success toast animation
   │
   ├─ screens/AlertsScreen.js ⭐ FOR CAREGIVER
   │  └─ "Alerts" screen
   │     ├─ Filter tabs: All, Unread, SOS, Meds, Check-in
   │     │
   │     ├─ AlertCard for each alert
   │     │  • Left: Icon by type
   │     │    - 🆘 Red for SOS
   │     │    - 💊 Orange for MISSED_MEDICATION
   │     │    - 📍 Blue for NO_CHECKIN
   │     │    - 📉 Gray for INACTIVE
   │     │
   │     │  • Middle:
   │     │    - Title (bold if unread)
   │     │    - Message (truncated)
   │     │    - Elderly name: "From [Name]"
   │     │    - Time: "2 minutes ago"
   │     │    - GPS: If SOS, show coordinates
   │     │
   │     │  • Right:
   │     │    - Unread dot (if not read)
   │     │    - Chevron icon
   │     │
   │     │  • Swipe actions:
   │     │    - Left: Delete
   │     │    - Right: Mark as read
   │     │
   │     ├─ Pull-to-refresh
   │     ├─ Pagination
   │     └─ onAlertPress(alertId)
   │        • Call: markAsRead(alertId)
   │        • Show AlertDetailModal
   │
   ├─ Alert Detail Modal
   │  └─ onAlertPress()
   │     • Full alert info
   │     • Elderly name + avatar + contact
   │     • GPS coordinates (if SOS)
   │     • Map view with marker
   │     • "Navigate to Location" button → Google Maps
   │     • "Call Elderly" button → Phone
   │     • "Close" button
   │
   ├─ hooks/useWebSocket.js
   │  • Subscribe to /topic/alerts/{caregiverId}
   │  • On new alert: 
   │    - Add to alerts list
   │    - Show local notification overlay
   │    - Play alert sound (if SOS)
   │    - Update unread count badge
   │
   └─ components/LocalNotificationOverlay.js
      └─ When new alert received:
         • Slide in from top
         • Show alert type + message + button
         • "View" button → Navigate to AlertsScreen
         • Auto-dismiss after 5 seconds
```

### Database:

```
📁 database/schema.sql
   └─ Bảng: alerts
      Columns: 
        - id, elderly_id (FK), caregiver_id (FK), alert_type, title, message
        - latitude, longitude (nullable)
        - is_read (default 0), created_at
      FK: elderly_id → users.id, caregiver_id → users.id
      Index: caregiver_id, created_at, is_read
      
      Ví dụ:
      id=1000, elderly_id=10, caregiver_id=20, type=SOS
      title="🆘 SOS Alert from Mr. Nguyen"
      message="Emergency help requested"
      latitude=10.7769, longitude=106.7009
      is_read=0, created_at=2024-01-15 14:30:45
   
   └─ Bảng: device_tokens
      Columns: id, user_id (FK), token, device_info, last_seen_at, revoked_at, created_at
      FK: user_id → users.id
      Index: user_id, token
      
      Ví dụ:
      id=500, user_id=20, token="ExponentPushToken[xxx]"
      device_info="iPhone 12 Pro", last_seen_at=2024-01-15 14:30, revoked_at=NULL
```

---

## 6️⃣ GỬI VỊ TRÍ GPS KHI SOS

### Mô tả chức năng:
Khi gửi SOS, hệ thống tự động lấy tọa độ GPS của điện thoại người cao tuổi và gửi kèm cảnh báo. Người giám hộ có thể xem vị trí trên bản đồ.

### File Backend:

```
📁 backend/src/main/java/com/eldercare/
   └─ model/Alert.java
      📌 Key fields for GPS:
      - latitude: BigDecimal(10, 8) - Kinh độ (±0.001 meters precision)
      - longitude: BigDecimal(11, 8) - Vĩ độ
      
      Ví dụ: latitude=10.7769, longitude=106.7009 (TP.HCM)
   
   └─ service/AlertService.java
      • createSosAlert(..., BigDecimal lat, BigDecimal lng, ...)
        - Store lat/lng in Alert record
        - Include in push notification payload
        - Include in WebSocket message
   
   └─ controller/AlertController.java
      • POST /alerts/sos
        - Body: {elderlyId, latitude, longitude, notes}
        └─ Backend receives GPS coordinates from app
```

### File Frontend:

```
📁 frontend/src/
   ├─ screens/ElderlyHomeScreen.js ⭐ CORE - Capture GPS
   │  └─ onSOS()
   │     1. Check location permission status
   │     2. If not granted:
   │        └─ Request permission: PermissionsAndroid.request()
   │        └─ Show modal: "Enable location for SOS?"
   │     3. Get current location:
   │        └─ location.getCurrentPositionAsync({
   │             accuracy: Accuracy.Balanced (±5-10 meters)
   │           })
   │        └─ Returns: {latitude, longitude, altitude, accuracy}
   │     4. Send SOS with GPS:
   │        └─ alertsApi.sendSos(elderlyId, lat, lng, notes)
   │     5. Fallback: If GPS times out (>5s), send SOS without GPS anyway
   │
   │  └─ GPS Permissions handling:
   │     // iOS
   │     ├─ NSLocationWhenInUseUsageDescription (Info.plist)
   │     ├─ NSLocationAlwaysAndWhenInUseUsageDescription
   │     └─ Request: Location.requestForegroundPermissionsAsync()
   │
   │     // Android
   │     ├─ android.permission.ACCESS_FINE_LOCATION (AndroidManifest.xml)
   │     ├─ android.permission.ACCESS_COARSE_LOCATION
   │     └─ Request: PermissionsAndroid.request()
   │
   ├─ api/alerts.js
   │  • sendSos(elderlyId, lat, lng, notes)
   │    - POST /api/alerts/sos
   │    - Body: {
   │        elderlyId: Long,
   │        latitude: Double,
   │        longitude: Double,
   │        notes: String (optional)
   │      }
   │    - Backend saves lat/lng in Alert table
   │
   └─ screens/AlertsScreen.js ⭐ FOR CAREGIVER - View GPS
      └─ Alert Detail Modal
         ├─ Display GPS coordinates
         │  • Latitude: 10.7769°N
         │  • Longitude: 106.7009°E
         │
         ├─ Map view (MapView component)
         │  • Show marker at GPS location
         │  • Centered on alert location
         │  • Zoom level: 15 (street level)
         │
         ├─ "Navigate to Location" button
         │  └─ Click → Opens Google Maps
         │     Linking.openURL(`https://maps.google.com/?q=${lat},${lng}`)
         │
         └─ "Call Elderly" button
            └─ Click → Make phone call
               Linking.openURL(`tel://${elderlyPhone}`)
```

### Database:

```
📁 database/schema.sql
   └─ Bảng: alerts
      📌 GPS columns:
      - latitude: DECIMAL(10, 8) NULL
        (Latitude with 8 decimal places = ~1cm accuracy)
      - longitude: DECIMAL(11, 8) NULL
        (Longitude with 8 decimal places = ~1cm accuracy)
      
      Ví dụ:
      SELECT id, elderly_id, latitude, longitude, created_at 
      FROM alerts 
      WHERE alert_type = 'SOS' AND created_at > DATE_SUB(NOW(), INTERVAL 1 DAY);
      
      Result:
      id=1000, elderly_id=10, latitude=10.7769, longitude=106.7009, 
      created_at=2024-01-15 14:30:45
```

---

## 7️⃣ CẢNH BÁO KHI KHÔNG ĐIỂM DANH HẰNG NGÀY

### Mô tả chức năng:
Mỗi ngày, hệ thống kiểm tra xem người cao tuổi có "điểm danh" (checkin) không. Nếu chưa, sẽ tự động gửi cảnh báo cho người giám hộ qua push notification.

### File Backend:

```
📁 backend/src/main/java/com/eldercare/
   └─ controller/CheckInController.java
      • POST /check-ins
        - Body: {elderlyId, checkInType: "ACTIVE" or "PASSIVE", latitude?, longitude?, notes?}
        - Response: {id, checkedAt, checkInType, ...}
        - Side effects: Create record, cancel NO_CHECKIN alerts, broadcast realtime
      
      • GET /check-ins/elderly/{elderlyId}
        - Query params: ?startDate=2024-01-01&endDate=2024-01-31
        - Response: List<CheckInDto> sorted by checkedAt DESC
      
      • GET /check-ins/daily-status
        - Response: {hasCheckedInToday: boolean, lastCheckInTime: timestamp, daysStreak: N}
        - Quick status check for UI
   
   └─ service/CheckInService.java
      • createCheckIn(Long elderlyId, CheckInType type, BigDecimal lat, BigDecimal lng, String notes)
        1. Validate elderly exists
        2. Create CheckIn entity:
           - elderly_id = elderlyId
           - check_in_type = type (ACTIVE or PASSIVE)
           - checked_at = now
           - latitude = lat (if provided)
           - longitude = lng (if provided)
           - notes = notes
        3. Save to DB
        4. Update elderly_profiles.last_checkin_at = now
        5. Cancel NO_CHECKIN alerts for today:
           - Query alert_history where type=NO_CHECKIN and DATE(created_at)=TODAY
           - Set is_read = true or delete
        6. Broadcast realtime: websocketService.broadcastCheckIn(...)
        7. Return DTO
      
      • hasCheckedInToday(Long elderlyId)
        - Query: EXISTS (SELECT 1 FROM check_ins 
                 WHERE elderly_id = ? AND DATE(checked_at) = DATE(NOW()))
        - Return boolean
      
      • getCheckInsByElderly(Long elderlyId, LocalDate start, LocalDate end)
        - Paginated query with date range
        - Order by checked_at DESC
      
      • getLastCheckInTime(Long elderlyId)
        - Query: SELECT MAX(checked_at) FROM check_ins WHERE elderly_id = ?
        - Return timestamp or NULL
   
   └─ model/CheckIn.java
      Fields:
        - id: Long
        - elderly_id: Long (FK)
        - check_in_type: Enum (ACTIVE, PASSIVE)
        - checked_at: Timestamp
        - latitude: BigDecimal(10, 8) (nullable)
        - longitude: BigDecimal(11, 8) (nullable)
        - notes: Text (nullable)
        - created_at: Timestamp
      
      Index: elderly_id, checked_at, check_in_type
   
   └─ model/CheckInType.java (Enum)
      • ACTIVE - User manually taps "Check-in" button
      • PASSIVE - Auto-detected from app activity (if user used app in last 30 min)
   
   └─ scheduler/DailyCheckinAlertScheduler.java ⭐ KEY COMPONENT
      @Scheduled(fixedRate = 600000) // Every 10 minutes
      
      • checkDailyCheckins()
        1. Get all active elderly users
        2. For EACH elderly:
           └─ Check if checked-in today:
              - Query: SELECT COUNT(*) FROM check_ins 
                       WHERE elderly_id = ? AND DATE(checked_at) = TODAY
              - If count == 0:
                 ├─ Check if alert already exists today:
                 │  └─ Query: SELECT * FROM alerts 
                 │            WHERE elderly_id = ? 
                 │            AND type = 'NO_CHECKIN'
                 │            AND DATE(created_at) = TODAY
                 │
                 ├─ If no alert today:
                 │  └─ Create new alert via alertService.createNoCheckinAlert(elderlyId)
                 │     - For each linked caregiver:
                 │       └─ Create Alert record
                 │       └─ Set type = NO_CHECKIN
                 │       └─ Set title = "[ElderlysName] hasn't checked-in"
                 │       └─ Set message = "Last checked in at [time]"
                 │
                 ├─ Send push notifications:
                 │  └─ pushService.sendPushNotification(caregiverId, title, message, data)
                 │  └─ priority = "high"
                 │  └─ Include elderly info in payload
                 │
                 ├─ Broadcast realtime:
                 │  └─ websocketService.broadcastAlert(alertDto)
                 │  └─ All caregivers see alert instantly
                 │
                 └─ Log: "Created NO_CHECKIN alert for elderly #123"
        
        3. Log: "Checked 50 elderly, found 5 without check-in"
      
      • resetDailyCheckinFlag()
        - Runs daily at 00:00 (midnight)
        - Optional: Clear old alerts, prepare for new day
      
      • trackPassiveActivity()
        - Runs every 15 minutes
        - For each elderly:
          └─ Check AppActivityLog for recent activity (last 30 minutes)
          └─ If activity found and not already checked-in:
             └─ Create passive CheckIn automatically
             └─ Update lastCheckinAt
   
   └─ model/AppActivityLog.java
      Fields:
        - id: Long
        - user_id: Long (FK)
        - activity_type: String (APP_OPENED, DATA_SENT, PAGE_VIEWED, etc.)
        - activity_at: Timestamp
        - created_at: Timestamp
      
      Purpose: Track when app is used, for passive check-in detection
```

### File Frontend:

```
📁 frontend/src/
   ├─ api/checkIns.js
   │  • createCheckIn(elderlyId, type='ACTIVE', lat, lng, notes)
   │    - POST /api/check-ins
   │    - Body: {elderlyId, checkInType, latitude?, longitude?, notes?}
   │    - Return: {id, checkedAt, ...}
   │  
   │  • getCheckInsByElderly(elderlyId, startDate, endDate)
   │    - GET /api/check-ins/elderly/{elderlyId}
   │    - Query: startDate, endDate
   │    - Return: paginated list
   │  
   │  • getDailyStatus(elderlyId)
   │    - GET /api/check-ins/daily-status
   │    - Return: {hasCheckedInToday, lastCheckInTime, daysStreak}
   │  
   │  • getCheckInStats(elderlyId, days)
   │    - GET /api/check-ins/stats?days=30
   │    - Return: {totalDays, checkedInCount, complianceRate}
   │
   ├─ screens/ElderlyHomeScreen.js ⭐ CORE - Check-in Button
   │  └─ "Emergency" section
   │     ├─ Check-in Button
   │     │  ├─ Text: "Check-in" or "Already checked-in ✓"
   │     │  ├─ Disabled if already checked-in today
   │     │  ├─ Color: green if done, gray if pending
   │     │  └─ onPress: onCheckIn()
   │     │     1. Show loading
   │     │     2. Try get GPS (optional)
   │     │     3. Call: checkInsApi.createCheckIn(elderlyId, 'ACTIVE', lat, lng)
   │     │     4. On success:
   │     │        - Show: "Check-in confirmed ✓"
   │     │        - Update hasCheckedInToday = true
   │     │        - Update button: "Already checked-in"
   │     │        - Cancel any NO_CHECKIN alerts
   │     │     5. On error: Show error, allow retry
   │     │
   │     └─ Streak badge (optional)
   │        "7 days checked-in ✓" (if hasCheckedInToday)
   │
   ├─ screens/CaregiverHomeScreen.js
   │  └─ "Tab 1: Elderly List"
   │     ├─ For each elderly: show status
   │     │  ├─ 🟢 "Online now" - active in last 30 min
   │     │  ├─ 🟡 "Last seen 2 hours ago"
   │     │  ├─ 🔴 "Offline - hasn't checked-in today"
   │     │  ├─ ⚠️  "Missing - 5 hours since last check-in"
   │     │
   │     ├─ Last check-in time displayed
   │     ├─ Pull-to-refresh
   │     └─ WebSocket subscription:
   │        • Subscribe to /topic/check-ins (all elderly)
   │        • On new check-in: Update status immediately
   │
   ├─ screens/AlertsScreen.js
   │  └─ Filter tab: 📍 "Check-in" alerts
   │     ├─ Shows NO_CHECKIN alerts
   │     ├─ Format: "[ElderlysName] hasn't checked-in"
   │     ├─ onAlertPress: Navigate to ElderlyDetailScreen
   │
   ├─ screens/ElderlyDetailScreen.js
   │  └─ "Tab 4: Check-in History"
   │     ├─ Date range picker
   │     ├─ List of check-in dates
   │     │  - Each row: Date | Time | Type (ACTIVE/PASSIVE)
   │     │
   │     ├─ Streak: "5 consecutive days checked-in"
   │     ├─ Compliance badge: "100% compliance"
   │     └─ Map view (if GPS available)
   │
   └─ hooks/useAppActivity.js
      └─ Log app activity to backend
         • APP_OPENED - when app starts
         • PAGE_VIEWED - when navigating to screen
         • DATA_SENT - when making API call
         └─ Used for passive check-in detection
```

### Database:

```
📁 database/schema.sql
   └─ Bảng: check_ins
      Columns: 
        - id, elderly_id (FK), check_in_type, checked_at, 
        - latitude, longitude (nullable), notes (nullable), created_at
      FK: elderly_id → users.id
      Index: elderly_id, checked_at, check_in_type
      
      Ví dụ:
      id=50, elderly_id=10, check_in_type=ACTIVE
      checked_at=2024-01-15 08:30:00
      latitude=10.7769, longitude=106.7009
      notes=NULL, created_at=2024-01-15 08:30:00
   
   └─ Bảng: app_activity_log
      Columns: id, user_id (FK), activity_type, activity_at, created_at
      FK: user_id → users.id
      Index: user_id, activity_at
      
      Ví dụ:
      id=1000, user_id=10, activity_type=APP_OPENED
      activity_at=2024-01-15 08:00:00
      created_at=2024-01-15 08:00:00
      
      (Dùng để detect passive check-in: nếu activity mới hơn 1 giờ → user still alive)
   
   └─ Bảng: alerts (already described in function 5)
      - Có thêm type = 'NO_CHECKIN'
      - Ví dụ:
        id=2000, elderly_id=10, caregiver_id=20
        type=NO_CHECKIN
        title="Mr. Nguyen hasn't checked-in today"
        message="Last check-in was yesterday at 5:30 PM"
        is_read=0, created_at=2024-01-15 15:00:00
```

---

## 📊 BẢNG TÓMEOM TẤT CẢ 7 CHỨC NĂNG

| # | Chức năng | Backend Files | Frontend Files | Database Tables |
|---|-----------|---------------|----------------|-----------------|
| 1 | CRUD Đơn thuốc | PrescriptionController, PrescriptionService, Prescription.java | PrescriptionsScreen, AddPrescriptionScreen, EditPrescriptionScreen, prescriptions.js | prescriptions, medications |
| 2 | Lịch uống | PrescriptionService (addSchedule) | AddPrescriptionScreen, EditPrescriptionScreen | medication_schedules |
| 3 | Xác nhận uống | MedicationHistoryController, MedicationHistoryService, WebSocketService | ElderlyHomeScreen (Confirm button), medicationHistory.js | medication_history |
| 4 | Lịch sử | MedicationHistoryService, MedicationReminderScheduler | ElderlyDetailScreen, ElderlyHomeScreen | medication_history |
| 5 | SOS Alert | AlertController, AlertService, PushService | ElderlyHomeScreen (SOS button), AlertsScreen, alerts.js | alerts, device_tokens |
| 6 | GPS on SOS | Alert.java (fields), AlertService | ElderlyHomeScreen (Location), AlertsScreen (Map) | alerts (lat/lng) |
| 7 | No Check-in | DailyCheckinAlertScheduler, CheckInService, CheckInController | ElderlyHomeScreen (Check-in button), CaregiverHomeScreen, checkIns.js | check_ins, alerts |

---

## 🎯 CORE SCREENS (Các màn hình chính)

1. **⭐ ElderlyHomeScreen.js** - Tất cả chức năng:
   - Chức năng 3: Xác nhận uống thuốc (Confirm Taken button)
   - Chức năng 4: Hiển thị lịch sử (Recent History section)
   - Chức năng 5: SOS Alert (SOS Button)
   - Chức năng 6: GPS capture cho SOS
   - Chức năng 7: Check-in button

2. **⭐ AlertsScreen.js** - Cảnh báo:
   - Chức năng 5: Hiển thị SOS alerts
   - Chức năng 6: Map view GPS
   - Chức năng 7: NO_CHECKIN alerts

3. **⭐ DailyCheckinAlertScheduler.java** - Background job:
   - Chức năng 7: Mỗi 10 phút check lần xem có check-in hay không

---

## 💡 KEY TECHNOLOGIES

- **WebSocket/STOMP**: Real-time updates cho UI (function 3, 4, 5, 7)
- **Expo Push API**: Push notifications (function 5, 7)
- **Expo Location**: GPS capture (function 6)
- **Spring Scheduler**: Background jobs (function 4, 7)
- **MySQL**: Store all data
- **React Native**: Mobile UI

---

**Báo cáo được tạo: 2026-05-26**
