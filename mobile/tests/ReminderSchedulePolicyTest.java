package dev.arrow.apk;
import java.time.*;
public final class ReminderSchedulePolicyTest {
 static void check(boolean x,String why){if(!x)throw new AssertionError(why);}
 static long time(String s,String zone){return LocalDateTime.parse(s).atZone(ZoneId.of(zone)).toInstant().toEpochMilli();}
 public static void main(String[] args){
  String zone="Asia/Kolkata";long a=time("2026-12-25T08:00",zone);
  check(ReminderSchedulePolicy.validId("1")&&!ReminderSchedulePolicy.validId("0")&&!ReminderSchedulePolicy.validId("9007199254740992"),"IDs bounded");
  check(ReminderSchedulePolicy.validStart(a-1,a,zone,"daily"),"future explicit");
  check(!ReminderSchedulePolicy.validStart(a,a,zone,"daily")&&!ReminderSchedulePolicy.validStart(a,a+ReminderSchedulePolicy.MAX_AHEAD+1,zone,"once"),"past/bound");
  check(!ReminderSchedulePolicy.validStart(a-1,a,"invalid/zone","daily")&&!ReminderSchedulePolicy.validStart(a-1,a,zone,"hourly"),"invalid zone/repeat");
  check(ReminderSchedulePolicy.next(a,a,zone,"once")==-1,"one-shot");
  check(ReminderSchedulePolicy.next(a,a,zone,"daily")==time("2026-12-26T08:00",zone),"daily local time");
  check(ReminderSchedulePolicy.next(a,time("2027-01-11T09:00",zone),zone,"weekly")==time("2027-01-15T08:00",zone),"skip missed weekly without backlog");
  String ny="America/New_York";long before=time("2027-03-13T08:00",ny);
  check(ReminderSchedulePolicy.next(before,before,ny,"daily")==time("2027-03-14T08:00",ny),"DST preserves wall clock");
  long gap=time("2027-03-13T02:30",ny);check(ReminderSchedulePolicy.next(gap,gap,ny,"daily")==time("2027-03-14T03:30",ny),"gap shifts forward");
  check(ReminderSchedulePolicy.next(gap,time("2027-03-14T03:30",ny),ny,"daily")==time("2027-03-15T02:30",ny),"anchor does not drift after gap");
  check(ReminderSchedulePolicy.validTimerSeconds(1)&&ReminderSchedulePolicy.validTimerSeconds(7200)&&!ReminderSchedulePolicy.validTimerSeconds(0)&&!ReminderSchedulePolicy.validTimerSeconds(7201),"timer bounds");
  check(ReminderSchedulePolicy.timerRemaining(8000,3000,4,4)==5000&&ReminderSchedulePolicy.timerRemaining(8000,9000,4,4)==0&&ReminderSchedulePolicy.timerRemaining(8000,3000,4,5)==-1,"monotonic elapsed / reboot");
  long lateFold=Instant.parse("2027-11-07T06:45:00Z").toEpochMilli();
  check(ReminderSchedulePolicy.next(lateFold,lateFold-3600000,ny,"weekly")==lateFold,"second occurrence retained if not yet due");
  check(ReminderSchedulePolicy.next(lateFold,lateFold,ny,"weekly")==Instant.parse("2027-11-14T06:45:00Z").toEpochMilli(),"no replay of another offset after selected overlap occurrence");
  check(ReminderSchedulePolicy.next(lateFold,lateFold,ny,"daily")==Instant.parse("2027-11-08T06:45:00Z").toEpochMilli(),"continue using the reviewed original zone and wall time");
  System.out.println("PASS reminder/timer scheduling policy, including explicit second fold and next daily/weekly occurrence (JVM, not Android delivery)");
 }
}
