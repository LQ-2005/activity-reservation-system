package com.activityreservation.campus;

import com.activityreservation.audit.AuditService;
import com.activityreservation.common.BusinessException;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Local campus authority. Course edits and reservation commits lock the same venue. */
@Service
public class CampusSchedule {
    private final JdbcTemplate db;
    private final AuditService audit;
    private final com.activityreservation.notification.NotificationOutboxService notifications;
    public CampusSchedule(JdbcTemplate db, AuditService audit,
                          com.activityreservation.notification.NotificationOutboxService notifications) {
        this.notifications = notifications;
        this.db = db;
        this.audit = audit;
    }

    public record Source(String code, String label, long version, Instant syncedAt, String state) {}
    public record Course(UUID id, String venueKey, String title, LocalDateTime startsAt, LocalDateTime endsAt) {}
    public record Slot(@NotBlank String venueKey, @NotBlank @Size(max=100) String title,
                       @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {}
    public record Check(UUID id, String title, String conflict, long version) {}
    public record Review(long version, @NotBlank @Size(max=400) String note) {}
    public record Snapshot(List<Source> sources, List<Course> courses, List<Check> pending) {}

    private List<Source> sources(boolean lock) {
        return db.query("""
                SELECT code, label, version, synced_at,
                  CASE WHEN state='READY' AND synced_at < statement_timestamp()-interval '24 hours'
                       THEN 'STALE' ELSE state END AS state
                FROM campus_source ORDER BY code
                """ + (lock ? " FOR SHARE" : ""),
                (rs,n) -> new Source(rs.getString(1), rs.getString(2), rs.getLong(3),
                        rs.getTimestamp(4).toInstant(), rs.getString(5)));
    }

    public Snapshot overview() {
        return new Snapshot(sources(false), db.query("""
                SELECT id,venue_key,title,starts_at,ends_at FROM campus_course ORDER BY starts_at
                """, (rs,n) -> new Course(rs.getObject(1,UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4,LocalDateTime.class), rs.getObject(5,LocalDateTime.class))),
                db.query("""
                    SELECT id,title,conflict_reason,entity_version FROM activity_applications
                    WHERE status='CONFLICT_PENDING' AND reviewed_version IS DISTINCT FROM entity_version
                    ORDER BY updated_at
                    """, (rs,n) -> new Check(rs.getObject(1,UUID.class), rs.getString(2),
                        rs.getString(3), rs.getLong(4))));
    }

    @Transactional
    public void review(String actor, UUID id, Review review) {
        var owners = db.queryForList("""
                UPDATE activity_applications SET reviewed_version=entity_version
                WHERE id=? AND entity_version=? AND status='CONFLICT_PENDING'
                  AND reviewed_version IS DISTINCT FROM entity_version RETURNING owner_id
                """, String.class, id, review.version());
        if (owners.isEmpty()) throw invalid("申请已变化或已处理，请刷新列表");
        audit.recordOperation(actor,"CAMPUS_REVIEW","ACTIVITY_APPLICATION",id,null,
                Map.of("note",review.note()),Map.of("version",review.version()));
        notifications.publish(id,"CAMPUS_REVIEW",owners.get(0),"预约冲突核对结果",
                "管理员核对意见：" + review.note() + "。预约尚未生效，请调整后重新提交。");
    }

    public String verify(boolean equipment, List<String> conflicts) {
        var rows = sources(true);
        var required = new HashSet<>(List.of("IDENTITY","VENUE","POLICY"));
        if (equipment) required.add("ASSET");
        var evidence = new ArrayList<String>();
        for (Source row : rows) {
            if (!required.remove(row.code())) continue;
            String issue = switch (row.state()) {
                case "READY" -> "";
                case "STALE" -> "数据已过期";
                case "OFFLINE" -> "来源不可用";
                default -> "数据映射异常";
            };
            if (!issue.isEmpty()) conflicts.add(row.label() + issue + "，请联系管理员核对并同步");
            evidence.add(row.label() + " v" + row.version() + " " + row.syncedAt() + " " + row.state());
        }
        if (!required.isEmpty()) conflicts.add("缺少校园数据来源，请联系管理员核对");
        return String.join("；", evidence);
    }

    // Successful local reads refresh timestamps. Faults persist until an explicit sync.
    @Scheduled(initialDelay=10000, fixedDelay=3600000)
    public void refresh() {
        db.update("UPDATE campus_source SET synced_at=statement_timestamp() WHERE state='READY'");
    }

    @Transactional
    public void sync(String actor, String code, String state) {
        if (!Set.of("READY","STALE","OFFLINE","INVALID").contains(state)) throw invalid("未知来源状态");
        int count = db.update("""
                UPDATE campus_source SET state=?,
                  synced_at=CASE WHEN ?='READY' THEN statement_timestamp() ELSE synced_at END,
                  version=version+CASE WHEN ?='READY' THEN 1 ELSE 0 END WHERE code=?
                """, state,state,state,code);
        if (count == 0) throw invalid("未知校园来源");
        audit.recordOperation(actor,"CAMPUS_SYNC","CAMPUS_SOURCE",
                UUID.nameUUIDFromBytes(code.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                null, Map.of("state",state), Map.of("code",code));
    }

    public Map<String,String> courses(LocalDateTime start, LocalDateTime end) {
        return db.query("SELECT venue_key,title FROM campus_course WHERE starts_at < ? AND ends_at > ?",
                (rs,n) -> Map.entry(rs.getString(1),rs.getString(2)), end,start)
                .stream().collect(Collectors.toMap(Map.Entry::getKey,Map.Entry::getValue,(x,y)->x+"、"+y));
    }

    @Transactional
    public void add(String actor, Slot slot) {
        if (!slot.endsAt().isAfter(slot.startsAt()) || !slot.startsAt().toLocalDate().equals(slot.endsAt().toLocalDate()))
            throw invalid("请填写同一天内有效的课程时间");
        var keys = db.queryForList("""
                SELECT l.resource_key FROM resource_locks l JOIN resource_catalog c USING(resource_key)
                WHERE l.resource_key=? AND c.active AND c.resource_type='VENUE' FOR UPDATE OF l
                """,String.class,slot.venueKey());
        if (keys.isEmpty()) throw invalid("请选择启用中的场地");
        if (courses(slot.startsAt(),slot.endsAt()).containsKey(slot.venueKey())
                || Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM resource_allocations a JOIN resource_commitments c ON c.id=a.commitment_id
                     WHERE c.status='ACTIVE' AND a.resource_key=? AND a.starts_at < ? AND a.ends_at > ?)
                    """,Boolean.class,slot.venueKey(),slot.endsAt(),slot.startsAt())))
            throw invalid("时段已有课程或正式预约，请先协调原占用");
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO campus_course VALUES (?,?,?,?,?)",id,slot.venueKey(),slot.title().trim(),slot.startsAt(),slot.endsAt());
        changed(actor,id,slot.venueKey(),"COURSE_ADDED");
    }

    @Transactional
    public void remove(String actor, UUID id) {
        var keys = db.queryForList("DELETE FROM campus_course WHERE id=? RETURNING venue_key",String.class,id);
        if (keys.isEmpty()) throw invalid("课程已移除");
        changed(actor,id,keys.get(0),"COURSE_REMOVED");
    }

    private void changed(String actor, UUID id, String key, String event) {
        db.update("UPDATE campus_source SET version=version+1, synced_at=statement_timestamp() WHERE code='VENUE' AND state='READY'");
        audit.recordOperation(actor,event,"CAMPUS_COURSE",id,null,Map.of("venue",key),Map.of());
    }

    private BusinessException invalid(String message) {
        return new BusinessException("CAMPUS_DATA_ERROR",message,HttpStatus.CONFLICT);
    }
}
