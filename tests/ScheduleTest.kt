import dev.adaptivewake.*
import java.time.*

fun main() {
    fun ms(t:String) = Instant.parse(t).toEpochMilli()
    val zone = ZoneId.of("UTC")
    val friday = ms("2027-01-01T07:00:00Z")
    val daily = Rule()
    val weekdays = daily.copy(days=31)
    check(weekdays.next(friday,zone) == ms("2027-01-04T07:00:00Z"))
    check(daily.copy(days=96).next(friday,zone) == friday + 86400000)
    val e = Entry(weekdays,friday)
    check(e.advance(friday - MINUTE,zone).at == weekdays.next(friday,zone))
    check(e.copy(rule=daily.copy(days=0)).advance(friday,zone).rule.enabled == false)
    val dst = ZoneId.of("America/New_York")
    val fall = ms("2026-11-01T05:30:00Z")
    check(Entry(Rule(hour=1,minute=30),fall).advance(fall, dst).at == ms("2026-11-02T06:30:00Z"))
    check(daily.copy(hour=2,minute=30).next(ms("2026-03-08T05:30:00Z"),dst) == ms("2026-03-08T07:30:00Z"))
    for (mask in 0..127) {
        val r = daily.copy(days=mask)
        val at = r.next(friday,zone)
        check(at > friday && at <= friday + 7 * 86400000L)
        check(mask == 0 || mask and (1 shl (Instant.ofEpochMilli(at).atZone(zone).dayOfWeek.value-1)) != 0)
    }
    val ringer = e.copy(session = Episode().ring(friday,false))
    check(ringer.acceptsAction(ringer.token,1))
    check(!ringer.acceptsAction(ringer.token,2) && !ringer.acceptsAction("stale",1))
    check(!ringer.advance(friday,zone).acceptsAction(ringer.token,1))
    val start = friday - MINUTE
    var s = Episode().ring(start,true).pause(start,friday,Step.CHECKING,5)
    check(s.due == friday)
    repeat(5) {
        val t = s.due
        s = s.ring(t,false).pause(t,friday,Step.CHECKING,5)
        check(s.due == t + CHECK_MS && s.rings == it + 2 && s.dismissals == s.rings && s.first == start)
    }
    s = s.ring(s.due,false).pause(s.due,friday,Step.SNOOZED,10)
    check(s.snoozes == 1 && s.early && s.due == s.since + 10 * MINUTE)
    val check = WakeCheck(friday)
    val now = friday+CHECK_MS
    fun burst(sec: Int) {
        repeat(10) { check.motion(friday+sec*1000L+it*100,if (it%2==0) 0f else 2f,0f,9f) }
    }
    burst(1)
    burst(120)
    burst(155)
    check.prediction(now-40_000,true,0.8)
    check.prediction(now-10_000,true,0.8)
    check(!check.ready(now)) // first few seconds and a single movement are insufficient
    burst(170)
    check(!check.ready(now-1))
    check(check.ready(now))
    check(!check.ready(now+46_000))
    check.lostContact()
    check(!check.ready(now))
    check.prediction(now,false,0.99)
    check(!check.ready(now))
    check(!WakeCheck(friday).ready(now))
    println("All day masks, DST, early wake, retries, snooze and post-dismiss evidence passed")
}
