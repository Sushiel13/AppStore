package com.appbucket.remindercall.core;

/** One reminder. Dates and times are wall-clock, so they stay right when the phone changes time zone. */
public class Rem {
    public String id = "", title = "", link = "", date = "", last = "";
    public int hour, minute;
    /** Minutes before the event that the call comes. */
    public int lead;
    /** Repeat days: bit 0 is Monday, bit 6 is Sunday. 0 means once. */
    public int days;
    /** The last event already called about, in local epoch seconds. */
    public long done;
    /** A snoozed or missed call to make again (real time in ms), what it is about, and how many redials so far. */
    public long retryAt, retryEvent;
    public int tries;
    /** What the alarm is set for now: real time in ms, and the event in local epoch seconds. */
    public long planAt, planEvent;
}
