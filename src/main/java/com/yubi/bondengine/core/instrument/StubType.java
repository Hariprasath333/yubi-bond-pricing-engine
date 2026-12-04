package com.yubi.bondengine.core.instrument;

/** How an irregular first period (issue date not on the regular grid) is handled. */
public enum StubType {
    /** First period runs from issue to the first regular coupon date (shorter than regular). */
    SHORT_FIRST,
    /** The short stub is merged into the next period, giving one long first period. */
    LONG_FIRST
}
