/**
 * ElderlyHomeScreen.js - Main home screen cho người cao tuổi (Chức năng 2, 3, 4, 5, 6, 7)
 * 
 * Mục đích:
 *   - Chức năng 2: Thiết lập lịch uống thuốc (Hiển thị lịch hôm nay)
 *   - Chức năng 3: Xác nhận đã uống thuốc (handleConfirmMed → API)
 *   - Chức năng 4: Ghi nhận lịch sử uống thuốc (Hiển thị hôm nay từ API)
 *   - Chức năng 5, 6: SOS khẩn cấp (handleSos + GPS location)
 *   - Chức năng 7: Điểm danh hằng ngày (handleCheckIn)
 * 
 * Key Features:
 *   1. Medication Schedule Today:
 *      - Load prescriptions + medication schedules từ API
 *      - buildTodaysSlots() → Parse schedules, tính thời gian uống
 *      - Hiển thị danh sách thuốc với giờ uống hôm nay
 *      - Elderly có thể bấm "Đã uống" hoặc "Bỏ qua"
 * 
 *   2. Confirm / Skip Medication:
 *      - handleConfirmMed() → Call API confirmTaken() → Update status=TAKEN
 *      - handleSkipMed() → Call API skip() → Update status=SKIPPED
 *      - Optimistic UI: Set optimisticTaken immediately (không chờ API response)
 *      - Real-time sync: WebSocket broadcast med-history update
 * 
 *   3. Daily Check-in:
 *      - handleCheckIn() → Call API create() → Ghi nhận: Elderly online, bình thường
 *      - Check-in type = ACTIVE (user-initiated)
 *      - Mỗi ngày chỉ check-in 1 lần
 * 
 *   4. SOS Emergency:
 *      - handleSos() → Request GPS location → Call API sendSos()
 *      - Send latitude, longitude với SOS alert
 *      - Caregiver nhận ngay (WebSocket + push notification)
 * 
 *   5. Real-time Sync (WebSocket):
 *      - Subscribe /topic/checkins/{userId} → Update check-ins realtime
 *      - Subscribe /topic/med-history/{userId} → Update med history realtime
 *      - Khi caregiver xác nhận từ app khác → Elderly thấy ngay
 * 
 * Component State:
 *   - prescriptions: Danh sách đơn thuốc của elderly
 *   - checkIns: Danh sách check-ins (mỗi ngày 1 lần)
 *   - medHistory: Lịch sử uống thuốc (hôm nay)
 *   - optimisticTaken: Set chứa schedules vừa được xác nhận (optimistic UI)
 *   - confirming: Current confirming slot (để disable button khi loading)
 * 
 * Performance:
 *   - useMemo(buildTodaysSlots) → Optimize: Không rebuild slots mỗi render
 *   - takenKeys: Memoized set → Fast lookup nếu một schedule đã taken
 *   - useSilentPolling: Fallback polling mỗi 3s nếu WebSocket drops
 * 
 * @component
 * @example
 *   // Usage
 *   <ElderlyHomeScreen navigation={navigation} />
 */
import React, { useState, useEffect, useMemo } from 'react';
import {
  View,
  Text,
  TouchableOpacity,
  StyleSheet,
  ScrollView,
  RefreshControl,
  ActivityIndicator,
} from 'react-native';
import * as Location from 'expo-location';
import { useAuth } from '../context/AuthContext';
import { useAlert } from '../utils/showAlert';
import { getByElderly } from '../api/prescriptions';
import { getByElderly as getCheckIns } from '../api/checkIns';
import { getByElderly as getMedHistory } from '../api/medicationHistory';
import { confirmTaken, skip } from '../api/medicationHistory';
import { sendSos } from '../api/alerts';
import { create } from '../api/checkIns';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { Client } from '@stomp/stompjs';
import { WS_URL } from '../api/chat';
import { useSilentPolling } from '../utils/useSilentPolling';

// Day abbreviations for filtering by day-of-week (SUN, MON, TUE, ...)
const DAY_ABBREV = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];

/**
 * buildTodaysSlots - Parse medication schedules và tính thời gian uống hôm nay
 * 
 * Dùng để: Từ danh sách prescriptions → Tìm những thuốc cần uống hôm nay
 * 
 * Logic:
 *   1. Duyệt tất cả prescriptions
 *   2. Với mỗi prescription, duyệt medications
 *   3. Với mỗi medication, duyệt schedules
 *   4. Filter:
 *      - isActive = true (schedule không bị disable)
 *      - dayOfWeek = 'ALL' hoặc bao gồm hôm nay (SUN, MON, ...)
 *   5. Tính key: `{scheduleId}-{date}T{time}`
 *   6. Merge với takenKeys: Xem thuốc này đã uống chưa
 *   7. Sort by timeLabel (sắp xếp theo giờ)
 * 
 * @param {Array} prescriptions - Danh sách prescriptions
 * @param {Set} takenKeys - Set contain schedules đã uống (dạng `{scheduleId}-{dateTime}`)
 * @param {Set} optimisticTaken - Optimistic updates từ pending requests
 * 
 * @returns {Array} - Danh sách medication slots hôm nay:
 *   [
 *     {
 *       key: "100-2024-01-15T08:00",
 *       scheduleId: 100,
 *       scheduledTime: "2024-01-15T08:00:00",
 *       name: "Paracetamol",
 *       dosage: "500mg",
 *       timeLabel: "08:00",
 *       taken: false
 *     },
 *     ...
 *   ]
 */
function buildTodaysSlots(prescriptions, takenKeys, optimisticTaken = new Set()) {
  const today = new Date();
  const dayAbbrev = DAY_ABBREV[today.getDay()];
  const pad = (n) => String(n).padStart(2, '0');
  const dateStr = `${today.getFullYear()}-${pad(today.getMonth() + 1)}-${pad(today.getDate())}`;

  const slots = [];
  (prescriptions || []).forEach((p) => {
    (p.medications || []).forEach((m) => {
      (m.schedules || []).forEach((s) => {
        if (!s.isActive) return;
        const dow = (s.dayOfWeek || 'ALL').toUpperCase();
        if (dow !== 'ALL' && !dow.split(/[,\s]+/).includes(dayAbbrev)) return;

        const timeStr = (s.timeOfDay || '08:00').toString();
        const t = timeStr.length >= 5 ? timeStr.substring(0, 5) : '08:00';
        const scheduledTime = `${dateStr}T${t}:00`;
        const key = `${s.id}-${dateStr}T${t}`;
        slots.push({
          key,
          scheduleId: s.id,
          scheduledTime,
          name: m.name,
          dosage: m.dosage || m.unit || '',
          timeLabel: t,
          taken: takenKeys.has(key) || optimisticTaken.has(key),
        });
      });
    });
  });
  slots.sort((a, b) => a.timeLabel.localeCompare(b.timeLabel));
  return slots;
}

export default function ElderlyHomeScreen({ navigation }) {
  const { user, logout } = useAuth();
  const { showAlert } = useAlert();
  const [prescriptions, setPrescriptions] = useState([]);
  const [checkIns, setCheckIns] = useState([]);
  const [medHistory, setMedHistory] = useState([]);
  const [refreshing, setRefreshing] = useState(false);
  const [confirming, setConfirming] = useState(null);
  const [optimisticTaken, setOptimisticTaken] = useState(new Set());

  /**
   * load - Fetch prescriptions, check-ins, medication history từ API
   * 
   * Gọi 3 API concurrently:
   *   1. getByElderly(userId) → Danh sách prescriptions
   *   2. getCheckIns(userId) → Danh sách check-ins
   *   3. getMedHistory(userId, start, end) → Lịch sử uống hôm nay
   * 
   * Reset optimisticTaken sau khi fetch (vì data từ API đã có)
   */
  const load = async () => {
    if (!user?.id) return;
    try {
      const today = new Date();
      const start = new Date(today.getFullYear(), today.getMonth(), today.getDate(), 0, 0, 0);
      const end = new Date(today.getFullYear(), today.getMonth(), today.getDate(), 23, 59, 59);
      const [presRes, checkRes, histRes] = await Promise.all([
        getByElderly(user.id),
        getCheckIns(user.id),
        getMedHistory(user.id, start, end).catch(() => ({ data: { data: [] } })),
      ]);
      setPrescriptions(presRes.data?.data || []);
      setCheckIns(checkRes.data?.data || []);
      setMedHistory(histRes.data?.data || []);
      setOptimisticTaken(new Set());
    } catch (e) {
      console.warn(e);
    }
  };

  // Load data khi component mount hoặc user thay đổi
  useEffect(() => {
    load();
  }, [user?.id]);

  // Fallback polling: Mỗi 3s gọi load() để sync data nếu WebSocket drops
  useSilentPolling(load, [user?.id], 3000, false);

  // Real-time sync via WebSocket (STOMP)
  // Subscribe: /topic/checkins/{userId} và /topic/med-history/{userId}
  // Mỗi lần caregiver xác nhận thuốc → Elderly thấy ngay (realtime update)
  useEffect(() => {
    let active = true;
    const connect = async () => {
      try {
        const token = await AsyncStorage.getItem('token');
        if (!token || !user?.id) return;
        const client = new Client({
          reconnectDelay: 2000,
          webSocketFactory: () =>
            new WebSocket(WS_URL, undefined, {
              headers: { Authorization: `Bearer ${token}` },
            }),
          onConnect: () => {
            if (!active) return;
            // Subscribe check-in updates
            client.subscribe(`/topic/checkins/${user.id}`, (msg) => {
              try {
                const body = JSON.parse(msg.body);
                setCheckIns((prev) => {
                  const idx = prev.findIndex((c) => c.id === body.id);
                  if (idx >= 0) {
                    const next = [...prev];
                    next[idx] = body;
                    return next;
                  }
                  return [body, ...(prev || [])];
                });
              } catch {}
            });
            // Subscribe medication history updates
            client.subscribe(`/topic/med-history/${user.id}`, (msg) => {
              try {
                const body = JSON.parse(msg.body);
                setMedHistory((prev) => {
                  // Nếu cùng schedule + cùng time → replace, else → prepend
                  const sid = body.medicationScheduleId;
                  const st = body.scheduledTime;
                  if (!sid || !st) return prev;
                  const idx = (prev || []).findIndex((h) =>
                    String(h.medicationScheduleId || h.medicationSchedule?.id) === String(sid) &&
                    String(h.scheduledTime) === String(st)
                  );
                  if (idx >= 0) {
                    const next = [...prev];
                    next[idx] = body;
                    return next;
                  }
                  return [body, ...(prev || [])];
                });
              } catch {}
            });
          },
        });
        client.activate();
        return client;
      } catch {
        return null;
      }
    };

    let stomp = null;
    connect().then((c) => { stomp = c; });
    return () => {
      active = false;
      try { stomp?.deactivate(); } catch {}
    };
  }, [user?.id]);

  // Memoize: Tính takenKeys từ medHistory (nhanh hơn)
  const takenKeys = useMemo(() => {
    const set = new Set();
    const norm = (s) => (s || '').replace(/\.\d+Z?$/, '').substring(0, 16);
    (medHistory || []).forEach((h) => {
      const sid = h.medicationScheduleId || h.medicationSchedule?.id;
      if (sid && h.scheduledTime) set.add(`${sid}-${norm(h.scheduledTime)}`);
    });
    return set;
  }, [medHistory]);

  // Memoize: Build today's slots (optimization)
  const todaysSlots = useMemo(
    () => buildTodaysSlots(prescriptions, takenKeys, optimisticTaken),
    [prescriptions, takenKeys, optimisticTaken]
  );

  /**
   * onRefresh - Handle pull-to-refresh
   * 
   * Gọi load() và update UI state
   */
  const onRefresh = async () => {
    setRefreshing(true);
    await load();
    setRefreshing(false);
  };

  /**
   * handleCheckIn - Elderly bấm "Điểm danh hôm nay" (CHỨC NĂNG 7)
   * 
   * Flow:
   *   1. Call API create(userId, 'ACTIVE', notes)
   *   2. Backend tạo CheckIn record + update elderly_profile
   *   3. Success → Show success alert + reload
   *   4. Error → Show error message
   */
  const handleCheckIn = async () => {
    try {
      await create(user.id, 'ACTIVE', 'Điểm danh chủ động', null, null);
      showAlert({ title: 'Thành công', message: 'Đã điểm danh an toàn', type: 'success', onConfirm: load });
    } catch (e) {
      const msg = e.response?.data?.message || 'Không thể điểm danh';
      showAlert({ title: 'Lỗi', message: msg, type: 'error' });
    }
  };

  /**
   * handleConfirmMed - Elderly bấm "Đã uống" (CHỨC NĂNG 3)
   * 
   * Flow:
   *   1. Optimistic UI: Set optimisticTaken immediately (không chờ API)
   *   2. Call API confirmTaken(scheduleId, scheduledTime)
   *   3. Success → Reload data
   *   4. Error → Revert optimisticTaken + show error
   * 
   * Optimistic UI: UX feels fast ngay lập tức
   */
  const handleConfirmMed = async (slot) => {
    if (slot.taken) return;
    setConfirming(slot.key);
    setOptimisticTaken((prev) => new Set(prev).add(slot.key));
    try {
      await confirmTaken(slot.scheduleId, slot.scheduledTime);
      await load();
    } catch (e) {
      setOptimisticTaken((prev) => {
        const s = new Set(prev);
        s.delete(slot.key);
        return s;
      });
      showAlert({ title: 'Lỗi', message: e.response?.data?.message || 'Không thể xác nhận', type: 'error' });
    } finally {
      setConfirming(null);
    }
  };

  /**
   * handleSkipMed - Elderly bấm "Bỏ qua" (CHỨC NĂNG 3)
   * 
   * Flow:
   *   1. Call API skip(scheduleId, scheduledTime, notes)
   *   2. Backend update status = SKIPPED
   *   3. Reload data
   */
  const handleSkipMed = async (slot) => {
    if (slot.taken) return;
    setConfirming(slot.key);
    try {
      await skip(slot.scheduleId, slot.scheduledTime, 'SKIPPED');
      await load();
    } catch (e) {
      showAlert({ title: 'Lỗi', message: e.response?.data?.message || 'Không thể bỏ qua', type: 'error' });
    } finally {
      setConfirming(null);
    }
  };

  const [sosSending, setSosSending] = useState(false);
  
  /**
   * handleSos - Elderly bấm "SOS Khẩn cấp" (CHỨC NĂNG 5, 6)
   * 
   * Flow:
   *   1. Request GPS permission + get location
   *   2. Call API sendSos(userId, latitude, longitude)
   *   3. Backend tạo Alert record + broadcast WebSocket + push notification
   *   4. Caregivers nhận ngay
   */
  const handleSos = async () => {
    if (sosSending) return;
    setSosSending(true);
    try {
      let lat = null;
      let lng = null;
      try {
        const { status } = await Location.requestForegroundPermissionsAsync();
        if (status === 'granted') {
          const loc = await Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.Balanced });
          if (loc?.coords) {
            lat = loc.coords.latitude;
            lng = loc.coords.longitude;
          }
        }
      } catch (_) {}
      await sendSos(user.id, lat, lng);
      showAlert({ title: 'Đã gửi', message: 'Đã gửi tín hiệu khẩn cấp đến người giám hộ', type: 'success' });
    } catch (e) {
      showAlert({ title: 'Lỗi', message: e.response?.data?.message || 'Không thể gửi SOS', type: 'error' });
    } finally {
      setSosSending(false);
    }
  };

  return (
    <ScrollView
      style={styles.container}
      refreshControl={
        <RefreshControl refreshing={refreshing} onRefresh={onRefresh} />
      }
    >
      <View style={styles.header}>
        <Text style={styles.greeting} numberOfLines={1}>Xin chào, {user?.fullName || ''}</Text>
        <View style={styles.headerActions}>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('Account')}>
            <Text style={styles.chatbotBtnText}>👤 TK</Text>
          </TouchableOpacity>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('ChatList')}>
            <Text style={styles.chatbotBtnText}>💬 Chat</Text>
          </TouchableOpacity>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('HealthTimeline', { elderlyId: user?.id, elderlyName: user?.fullName })}>
            <Text style={styles.chatbotBtnText}>🩺 Sức khoẻ</Text>
          </TouchableOpacity>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('Chatbot')}>
            <Text style={styles.chatbotBtnText}>💊 Thuốc</Text>
          </TouchableOpacity>
          <TouchableOpacity onPress={logout} style={styles.logoutBtn}>
            <Text style={styles.logoutText}>Đăng xuất</Text>
          </TouchableOpacity>
        </View>
      </View>

      <View style={styles.card}>
        <Text style={styles.cardTitle}>Điểm danh sức khỏe</Text>
        <TouchableOpacity style={styles.checkInBtn} onPress={handleCheckIn}>
          <Text style={styles.checkInText}>Điểm danh hôm nay</Text>
        </TouchableOpacity>
        <Text style={styles.hint}>Lịch sử: {checkIns.length} lần gần đây</Text>
      </View>

      {todaysSlots.length > 0 && (
        <View style={styles.card}>
          <View style={styles.cardHeader}>
            <Text style={styles.cardTitle}>Thuốc hôm nay</Text>
          </View>
          {todaysSlots.map((slot) => (
            <View key={slot.key} style={styles.medSlot}>
              <View style={styles.medSlotInfo}>
                <Text style={styles.medSlotName}>{slot.name}</Text>
                <Text style={styles.medSlotMeta}>
                  {slot.timeLabel} {slot.dosage ? `• ${slot.dosage}` : ''}
                </Text>
              </View>
              {slot.taken ? (
                <View style={styles.medSlotDoneWrap}>
                  <Text style={styles.medSlotDone}>✓ Đã uống</Text>
                </View>
              ) : (
                <View style={styles.medSlotRight}>
                  <Text style={styles.medSlotPending}>Chưa uống</Text>
                  {user?.role === 'CAREGIVER' && (
                    <TouchableOpacity
                      style={[styles.medSlotSkipBtn, confirming === slot.key && styles.medSlotBtnDisabled]}
                      onPress={() => handleSkipMed(slot)}
                      disabled={confirming === slot.key}
                    >
                      <Text style={styles.medSlotSkipText}>Bỏ qua</Text>
                    </TouchableOpacity>
                  )}
                  <TouchableOpacity
                    style={[styles.medSlotBtn, confirming === slot.key && styles.medSlotBtnDisabled]}
                    onPress={() => handleConfirmMed(slot)}
                    disabled={confirming === slot.key}
                  >
                    {confirming === slot.key ? (
                      <ActivityIndicator size="small" color="#fff" />
                    ) : (
                      <Text style={styles.medSlotBtnText}>Đã uống</Text>
                    )}
                  </TouchableOpacity>
                </View>
              )}
            </View>
          ))}
        </View>
      )}

      <View style={styles.card}>
        <View style={styles.cardHeader}>
          <Text style={styles.cardTitle}>Đơn thuốc</Text>
          <TouchableOpacity onPress={() => navigation.navigate('Prescriptions')}>
            <Text style={styles.link}>Xem tất cả</Text>
          </TouchableOpacity>
        </View>
        {prescriptions.length === 0 ? (
          <Text style={styles.empty}>Chưa có đơn thuốc</Text>
        ) : (
          prescriptions.slice(0, 3).map((p) => (
            <View key={p.id} style={styles.presItem}>
              <Text style={styles.presTitle}>{p.title}</Text>
              <Text style={styles.presSub}>{p.doctorName || 'Không rõ bác sĩ'}</Text>
            </View>
          ))
        )}
      </View>

      <TouchableOpacity
        style={[styles.sosBtn, sosSending && styles.sosBtnDisabled]}
        onPress={handleSos}
        disabled={sosSending}
      >
        {sosSending ? (
          <ActivityIndicator color="#fff" />
        ) : (
          <Text style={styles.sosText}>🆘 SOS Khẩn cấp</Text>
        )}
      </TouchableOpacity>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: '#f5f5f5',
  },
  header: {
    padding: 16,
    backgroundColor: '#0f766e',
  },
  greeting: {
    fontSize: 18,
    color: '#fff',
    fontWeight: '600',
    marginBottom: 10,
  },
  headerActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    flexWrap: 'wrap',
  },
  chatbotBtn: {
    backgroundColor: 'rgba(255,255,255,0.2)',
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 8,
  },
  chatbotBtnText: { color: '#fff', fontSize: 13, fontWeight: '500' },
  logoutBtn: {
    padding: 8,
  },
  logoutText: {
    color: '#fff',
    fontSize: 14,
  },
  card: {
    backgroundColor: '#fff',
    margin: 16,
    padding: 16,
    borderRadius: 12,
  },
  cardHeader: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
  },
  cardTitle: {
    fontSize: 18,
    fontWeight: '600',
    marginBottom: 12,
  },
  link: {
    color: '#0f766e',
    fontSize: 14,
  },
  checkInBtn: {
    backgroundColor: '#0f766e',
    padding: 14,
    borderRadius: 8,
    alignItems: 'center',
  },
  checkInText: {
    color: '#fff',
    fontSize: 16,
    fontWeight: '600',
  },
  hint: {
    fontSize: 12,
    color: '#666',
    marginTop: 8,
  },
  empty: {
    color: '#999',
  },
  presItem: {
    paddingVertical: 8,
    borderBottomWidth: 1,
    borderBottomColor: '#eee',
  },
  presTitle: {
    fontSize: 16,
  },
  presSub: {
    fontSize: 12,
    color: '#666',
  },
  medSlot: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 10,
    borderBottomWidth: 1,
    borderBottomColor: '#eee',
  },
  medSlotInfo: { flex: 1 },
  medSlotName: { fontSize: 15, fontWeight: '600' },
  medSlotMeta: { fontSize: 12, color: '#666', marginTop: 2 },
  medSlotRight: { alignItems: 'flex-end', gap: 8 },
  medSlotPending: { fontSize: 13, color: '#9ca3af' },
  medSlotBtn: {
    backgroundColor: '#0f766e',
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 8,
    minWidth: 80,
    alignItems: 'center',
  },
  medSlotBtnDisabled: { opacity: 0.7 },
  medSlotBtnText: { color: '#fff', fontSize: 13, fontWeight: '600' },
  medSlotSkipBtn: {
    borderWidth: 1,
    borderColor: '#e5e7eb',
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 8,
    minWidth: 80,
    alignItems: 'center',
    backgroundColor: '#fff',
  },
  medSlotSkipText: { color: '#374151', fontSize: 13, fontWeight: '700' },
  medSlotDoneWrap: {
    backgroundColor: '#dcfce7',
    paddingHorizontal: 14,
    paddingVertical: 8,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: '#22c55e',
  },
  medSlotDone: { color: '#15803d', fontSize: 14, fontWeight: '700' },
  sosBtn: {
    backgroundColor: '#dc2626',
    margin: 16,
    padding: 16,
    borderRadius: 12,
    alignItems: 'center',
  },
  sosBtnDisabled: { opacity: 0.8 },
  sosText: {
    color: '#fff',
    fontSize: 18,
    fontWeight: 'bold',
  },
});
import {
  View,
  Text,
  TouchableOpacity,
  StyleSheet,
  ScrollView,
  RefreshControl,
  ActivityIndicator,
} from 'react-native';
import * as Location from 'expo-location';
import { useAuth } from '../context/AuthContext';
import { useAlert } from '../utils/showAlert';
import { getByElderly } from '../api/prescriptions';
import { getByElderly as getCheckIns } from '../api/checkIns';
import { getByElderly as getMedHistory } from '../api/medicationHistory';
import { confirmTaken, skip } from '../api/medicationHistory';
import { sendSos } from '../api/alerts';
import { create } from '../api/checkIns';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { Client } from '@stomp/stompjs';
import { WS_URL } from '../api/chat';
import { useSilentPolling } from '../utils/useSilentPolling';

const DAY_ABBREV = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];

function buildTodaysSlots(prescriptions, takenKeys, optimisticTaken = new Set()) {
  const today = new Date();
  const dayAbbrev = DAY_ABBREV[today.getDay()];
  const pad = (n) => String(n).padStart(2, '0');
  const dateStr = `${today.getFullYear()}-${pad(today.getMonth() + 1)}-${pad(today.getDate())}`;

  const slots = [];
  (prescriptions || []).forEach((p) => {
    (p.medications || []).forEach((m) => {
      (m.schedules || []).forEach((s) => {
        if (!s.isActive) return;
        const dow = (s.dayOfWeek || 'ALL').toUpperCase();
        if (dow !== 'ALL' && !dow.split(/[,\s]+/).includes(dayAbbrev)) return;

        const timeStr = (s.timeOfDay || '08:00').toString();
        const t = timeStr.length >= 5 ? timeStr.substring(0, 5) : '08:00';
        const scheduledTime = `${dateStr}T${t}:00`;
        const key = `${s.id}-${dateStr}T${t}`;
        slots.push({
          key,
          scheduleId: s.id,
          scheduledTime,
          name: m.name,
          dosage: m.dosage || m.unit || '',
          timeLabel: t,
          taken: takenKeys.has(key) || optimisticTaken.has(key),
        });
      });
    });
  });
  slots.sort((a, b) => a.timeLabel.localeCompare(b.timeLabel));
  return slots;
}

export default function ElderlyHomeScreen({ navigation }) {
  const { user, logout } = useAuth();
  const { showAlert } = useAlert();
  const [prescriptions, setPrescriptions] = useState([]);
  const [checkIns, setCheckIns] = useState([]);
  const [medHistory, setMedHistory] = useState([]);
  const [refreshing, setRefreshing] = useState(false);
  const [confirming, setConfirming] = useState(null);
  const [optimisticTaken, setOptimisticTaken] = useState(new Set());

  const load = async () => {
    if (!user?.id) return;
    try {
      const today = new Date();
      const start = new Date(today.getFullYear(), today.getMonth(), today.getDate(), 0, 0, 0);
      const end = new Date(today.getFullYear(), today.getMonth(), today.getDate(), 23, 59, 59);
      const [presRes, checkRes, histRes] = await Promise.all([
        getByElderly(user.id),
        getCheckIns(user.id),
        getMedHistory(user.id, start, end).catch(() => ({ data: { data: [] } })),
      ]);
      setPrescriptions(presRes.data?.data || []);
      setCheckIns(checkRes.data?.data || []);
      setMedHistory(histRes.data?.data || []);
      setOptimisticTaken(new Set());
    } catch (e) {
      console.warn(e);
    }
  };

  useEffect(() => {
    load();
  }, [user?.id]);

  // fallback polling: keeps UI fresh if WS drops
  useSilentPolling(load, [user?.id], 3000, false);

  // realtime sync for check-ins + medication history (no pull-to-refresh)
  useEffect(() => {
    let active = true;
    const connect = async () => {
      try {
        const token = await AsyncStorage.getItem('token');
        if (!token || !user?.id) return;
        const client = new Client({
          reconnectDelay: 2000,
          webSocketFactory: () =>
            new WebSocket(WS_URL, undefined, {
              headers: { Authorization: `Bearer ${token}` },
            }),
          onConnect: () => {
            if (!active) return;
            client.subscribe(`/topic/checkins/${user.id}`, (msg) => {
              try {
                const body = JSON.parse(msg.body);
                setCheckIns((prev) => {
                  const idx = prev.findIndex((c) => c.id === body.id);
                  if (idx >= 0) {
                    const next = [...prev];
                    next[idx] = body;
                    return next;
                  }
                  return [body, ...(prev || [])];
                });
              } catch {}
            });
            client.subscribe(`/topic/med-history/${user.id}`, (msg) => {
              try {
                const body = JSON.parse(msg.body);
                setMedHistory((prev) => {
                  // replace if same scheduleId + scheduledTime, else prepend
                  const sid = body.medicationScheduleId;
                  const st = body.scheduledTime;
                  if (!sid || !st) return prev;
                  const idx = (prev || []).findIndex((h) =>
                    String(h.medicationScheduleId || h.medicationSchedule?.id) === String(sid) &&
                    String(h.scheduledTime) === String(st)
                  );
                  if (idx >= 0) {
                    const next = [...prev];
                    next[idx] = body;
                    return next;
                  }
                  return [body, ...(prev || [])];
                });
              } catch {}
            });
          },
        });
        client.activate();
        return client;
      } catch {
        return null;
      }
    };

    let stomp = null;
    connect().then((c) => { stomp = c; });
    return () => {
      active = false;
      try { stomp?.deactivate(); } catch {}
    };
  }, [user?.id]);

  const takenKeys = useMemo(() => {
    const set = new Set();
    const norm = (s) => (s || '').replace(/\.\d+Z?$/, '').substring(0, 16);
    (medHistory || []).forEach((h) => {
      const sid = h.medicationScheduleId || h.medicationSchedule?.id;
      if (sid && h.scheduledTime) set.add(`${sid}-${norm(h.scheduledTime)}`);
    });
    return set;
  }, [medHistory]);

  const todaysSlots = useMemo(
    () => buildTodaysSlots(prescriptions, takenKeys, optimisticTaken),
    [prescriptions, takenKeys, optimisticTaken]
  );

  const onRefresh = async () => {
    setRefreshing(true);
    await load();
    setRefreshing(false);
  };

  const handleCheckIn = async () => {
    try {
      await create(user.id, 'ACTIVE', 'Điểm danh chủ động', null, null);
      showAlert({ title: 'Thành công', message: 'Đã điểm danh an toàn', type: 'success', onConfirm: load });
    } catch (e) {
      const msg = e.response?.data?.message || 'Không thể điểm danh';
      showAlert({ title: 'Lỗi', message: msg, type: 'error' });
    }
  };

  const handleConfirmMed = async (slot) => {
    if (slot.taken) return;
    setConfirming(slot.key);
    setOptimisticTaken((prev) => new Set(prev).add(slot.key));
    try {
      await confirmTaken(slot.scheduleId, slot.scheduledTime);
      await load();
    } catch (e) {
      setOptimisticTaken((prev) => {
        const s = new Set(prev);
        s.delete(slot.key);
        return s;
      });
      showAlert({ title: 'Lỗi', message: e.response?.data?.message || 'Không thể xác nhận', type: 'error' });
    } finally {
      setConfirming(null);
    }
  };

  const handleSkipMed = async (slot) => {
    if (slot.taken) return;
    setConfirming(slot.key);
    try {
      await skip(slot.scheduleId, slot.scheduledTime, 'SKIPPED');
      await load();
    } catch (e) {
      showAlert({ title: 'Lỗi', message: e.response?.data?.message || 'Không thể bỏ qua', type: 'error' });
    } finally {
      setConfirming(null);
    }
  };

  const [sosSending, setSosSending] = useState(false);
  const handleSos = async () => {
    if (sosSending) return;
    setSosSending(true);
    try {
      let lat = null;
      let lng = null;
      try {
        const { status } = await Location.requestForegroundPermissionsAsync();
        if (status === 'granted') {
          const loc = await Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.Balanced });
          if (loc?.coords) {
            lat = loc.coords.latitude;
            lng = loc.coords.longitude;
          }
        }
      } catch (_) {}
      await sendSos(user.id, lat, lng);
      showAlert({ title: 'Đã gửi', message: 'Đã gửi tín hiệu khẩn cấp đến người giám hộ', type: 'success' });
    } catch (e) {
      showAlert({ title: 'Lỗi', message: e.response?.data?.message || 'Không thể gửi SOS', type: 'error' });
    } finally {
      setSosSending(false);
    }
  };

  return (
    <ScrollView
      style={styles.container}
      refreshControl={
        <RefreshControl refreshing={refreshing} onRefresh={onRefresh} />
      }
    >
      <View style={styles.header}>
        <Text style={styles.greeting} numberOfLines={1}>Xin chào, {user?.fullName || ''}</Text>
        <View style={styles.headerActions}>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('Account')}>
            <Text style={styles.chatbotBtnText}>👤 TK</Text>
          </TouchableOpacity>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('ChatList')}>
            <Text style={styles.chatbotBtnText}>💬 Chat</Text>
          </TouchableOpacity>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('HealthTimeline', { elderlyId: user?.id, elderlyName: user?.fullName })}>
            <Text style={styles.chatbotBtnText}>🩺 Sức khoẻ</Text>
          </TouchableOpacity>
          <TouchableOpacity style={styles.chatbotBtn} onPress={() => navigation.navigate('Chatbot')}>
            <Text style={styles.chatbotBtnText}>💊 Thuốc</Text>
          </TouchableOpacity>
          <TouchableOpacity onPress={logout} style={styles.logoutBtn}>
            <Text style={styles.logoutText}>Đăng xuất</Text>
          </TouchableOpacity>
        </View>
      </View>

      <View style={styles.card}>
        <Text style={styles.cardTitle}>Điểm danh sức khỏe</Text>
        <TouchableOpacity style={styles.checkInBtn} onPress={handleCheckIn}>
          <Text style={styles.checkInText}>Điểm danh hôm nay</Text>
        </TouchableOpacity>
        <Text style={styles.hint}>Lịch sử: {checkIns.length} lần gần đây</Text>
      </View>

      {todaysSlots.length > 0 && (
        <View style={styles.card}>
          <View style={styles.cardHeader}>
            <Text style={styles.cardTitle}>Thuốc hôm nay</Text>
          </View>
          {todaysSlots.map((slot) => (
            <View key={slot.key} style={styles.medSlot}>
              <View style={styles.medSlotInfo}>
                <Text style={styles.medSlotName}>{slot.name}</Text>
                <Text style={styles.medSlotMeta}>
                  {slot.timeLabel} {slot.dosage ? `• ${slot.dosage}` : ''}
                </Text>
              </View>
              {slot.taken ? (
                <View style={styles.medSlotDoneWrap}>
                  <Text style={styles.medSlotDone}>✓ Đã uống</Text>
                </View>
              ) : (
                <View style={styles.medSlotRight}>
                  <Text style={styles.medSlotPending}>Chưa uống</Text>
                  {user?.role === 'CAREGIVER' && (
                    <TouchableOpacity
                      style={[styles.medSlotSkipBtn, confirming === slot.key && styles.medSlotBtnDisabled]}
                      onPress={() => handleSkipMed(slot)}
                      disabled={confirming === slot.key}
                    >
                      <Text style={styles.medSlotSkipText}>Bỏ qua</Text>
                    </TouchableOpacity>
                  )}
                  <TouchableOpacity
                    style={[styles.medSlotBtn, confirming === slot.key && styles.medSlotBtnDisabled]}
                    onPress={() => handleConfirmMed(slot)}
                    disabled={confirming === slot.key}
                  >
                    {confirming === slot.key ? (
                      <ActivityIndicator size="small" color="#fff" />
                    ) : (
                      <Text style={styles.medSlotBtnText}>Đã uống</Text>
                    )}
                  </TouchableOpacity>
                </View>
              )}
            </View>
          ))}
        </View>
      )}

      <View style={styles.card}>
        <View style={styles.cardHeader}>
          <Text style={styles.cardTitle}>Đơn thuốc</Text>
          <TouchableOpacity onPress={() => navigation.navigate('Prescriptions')}>
            <Text style={styles.link}>Xem tất cả</Text>
          </TouchableOpacity>
        </View>
        {prescriptions.length === 0 ? (
          <Text style={styles.empty}>Chưa có đơn thuốc</Text>
        ) : (
          prescriptions.slice(0, 3).map((p) => (
            <View key={p.id} style={styles.presItem}>
              <Text style={styles.presTitle}>{p.title}</Text>
              <Text style={styles.presSub}>{p.doctorName || 'Không rõ bác sĩ'}</Text>
            </View>
          ))
        )}
      </View>

      <TouchableOpacity
        style={[styles.sosBtn, sosSending && styles.sosBtnDisabled]}
        onPress={handleSos}
        disabled={sosSending}
      >
        {sosSending ? (
          <ActivityIndicator color="#fff" />
        ) : (
          <Text style={styles.sosText}>🆘 SOS Khẩn cấp</Text>
        )}
      </TouchableOpacity>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: '#f5f5f5',
  },
  header: {
    padding: 16,
    backgroundColor: '#0f766e',
  },
  greeting: {
    fontSize: 18,
    color: '#fff',
    fontWeight: '600',
    marginBottom: 10,
  },
  headerActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    flexWrap: 'wrap',
  },
  chatbotBtn: {
    backgroundColor: 'rgba(255,255,255,0.2)',
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 8,
  },
  chatbotBtnText: { color: '#fff', fontSize: 13, fontWeight: '500' },
  logoutBtn: {
    padding: 8,
  },
  logoutText: {
    color: '#fff',
    fontSize: 14,
  },
  card: {
    backgroundColor: '#fff',
    margin: 16,
    padding: 16,
    borderRadius: 12,
  },
  cardHeader: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
  },
  cardTitle: {
    fontSize: 18,
    fontWeight: '600',
    marginBottom: 12,
  },
  link: {
    color: '#0f766e',
    fontSize: 14,
  },
  checkInBtn: {
    backgroundColor: '#0f766e',
    padding: 14,
    borderRadius: 8,
    alignItems: 'center',
  },
  checkInText: {
    color: '#fff',
    fontSize: 16,
    fontWeight: '600',
  },
  hint: {
    fontSize: 12,
    color: '#666',
    marginTop: 8,
  },
  empty: {
    color: '#999',
  },
  presItem: {
    paddingVertical: 8,
    borderBottomWidth: 1,
    borderBottomColor: '#eee',
  },
  presTitle: {
    fontSize: 16,
  },
  presSub: {
    fontSize: 12,
    color: '#666',
  },
  medSlot: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 10,
    borderBottomWidth: 1,
    borderBottomColor: '#eee',
  },
  medSlotInfo: { flex: 1 },
  medSlotName: { fontSize: 15, fontWeight: '600' },
  medSlotMeta: { fontSize: 12, color: '#666', marginTop: 2 },
  medSlotRight: { alignItems: 'flex-end', gap: 8 },
  medSlotPending: { fontSize: 13, color: '#9ca3af' },
  medSlotBtn: {
    backgroundColor: '#0f766e',
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 8,
    minWidth: 80,
    alignItems: 'center',
  },
  medSlotBtnDisabled: { opacity: 0.7 },
  medSlotBtnText: { color: '#fff', fontSize: 13, fontWeight: '600' },
  medSlotSkipBtn: {
    borderWidth: 1,
    borderColor: '#e5e7eb',
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 8,
    minWidth: 80,
    alignItems: 'center',
    backgroundColor: '#fff',
  },
  medSlotSkipText: { color: '#374151', fontSize: 13, fontWeight: '700' },
  medSlotDoneWrap: {
    backgroundColor: '#dcfce7',
    paddingHorizontal: 14,
    paddingVertical: 8,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: '#22c55e',
  },
  medSlotDone: { color: '#15803d', fontSize: 14, fontWeight: '700' },
  sosBtn: {
    backgroundColor: '#dc2626',
    margin: 16,
    padding: 16,
    borderRadius: 12,
    alignItems: 'center',
  },
  sosBtnDisabled: { opacity: 0.8 },
  sosText: {
    color: '#fff',
    fontSize: 18,
    fontWeight: 'bold',
  },
});
