package com.services.catalog;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class DiscoveryAvailability {
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcTemplate jdbc;

    DiscoveryAvailability(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Read-only indication for discovery. The booking engine must verify again under lock.
    private static final String MATCHING_SLOTS = """
            candidates as (
                select r.id, p.requested_start, p.business_now,
                    timestampadd(minute, r.estimated_turn_minutes, p.requested_start) as requested_end
                from restaurant r cross join request_time p
                where r.status = 'ACTIVE' and r.slot_step_minutes > 0
                    and (p.restaurant_id is null or p.restaurant_id = r.id)
                    and mod(minute(p.requested_start), r.slot_step_minutes) = 0 and second(p.requested_start) = 0
                    and p.requested_start >= timestampadd(minute, r.min_advance_minutes, p.business_now)
                    and p.requested_start <= timestampadd(day, r.max_advance_days, p.business_now)
            )
            select r.id, r.requested_start from candidates r
            left join special_schedule s on s.restaurant_id = r.id and s.specific_date = cast(r.requested_start as date)
            where cast(r.requested_start as date) = cast(r.requested_end as date)
                and coalesce(s.is_closed, false) = false
                and (
                    (s.opens_at is not null and s.closes_at is not null
                        and s.opens_at <= cast(r.requested_start as time) and s.closes_at >= cast(r.requested_end as time))
                    or ((s.opens_at is null or s.closes_at is null) and exists (
                        select 1 from opening_hour h where h.restaurant_id = r.id
                            and h.day_of_week = mod(dayofweek(r.requested_start) + 5, 7) + 1
                            and h.opens_at <= cast(r.requested_start as time) and h.closes_at >= cast(r.requested_end as time)
                    ))
                )
                and exists (
                    select 1 from dining_table t where t.restaurant_id = r.id and t.is_active = true
                        and ? between t.min_party_size and t.capacity
                        and not exists (
                            select 1 from reservation_table rt join reservation b
                                on b.id = rt.reservation_id and b.restaurant_id = r.id
                            where rt.table_id = t.id and rt.restaurant_id = r.id and b.starts_at < r.requested_end
                                and (b.status in ('CONFIRMED', 'CHECKED_IN')
                                    or (b.status = 'PENDING_APPROVAL' and (b.approval_expires_at is null
                                        or b.approval_expires_at > r.business_now))
                                    or (b.status = 'PENDING_PAYMENT' and b.payment_expires_at > r.business_now))
                                and (case when b.status = 'CHECKED_IN' then
                                    greatest(b.ends_at, timestampadd(minute, 15, r.business_now))
                                    else b.ends_at end) > r.requested_start
                        )
                )
            """;

    List<Long> matchingRestaurants(LocalDateTime start, int guests) {
        return jdbc.query("""
            with request_time as (
                select cast(? as datetime) as requested_start, cast(? as datetime) as business_now, null as restaurant_id
            ),
            """ + MATCHING_SLOTS, (result, index) -> result.getLong("id"), start, LocalDateTime.now(BUSINESS_ZONE), guests);
    }

    List<LocalDateTime> preview(long id, LocalDate date, int guests) {
        return jdbc.query("""
            with digits as (
                select 0 as digit union all select 1 union all select 2 union all select 3 union all select 4
                union all select 5 union all select 6 union all select 7 union all select 8 union all select 9
            ),
            request_time as (
                select timestampadd(minute, (tens.digit * 10 + units.digit) * 15, cast(? as datetime)) as requested_start,
                    cast(? as datetime) as business_now, cast(? as decimal(19, 0)) as restaurant_id
                from digits tens cross join digits units where tens.digit * 10 + units.digit < 96
            ),
            """ + MATCHING_SLOTS + " order by r.requested_start",
            (result, index) -> result.getObject("requested_start", LocalDateTime.class),
            date.atStartOfDay(), LocalDateTime.now(BUSINESS_ZONE), id, guests);
    }
}
