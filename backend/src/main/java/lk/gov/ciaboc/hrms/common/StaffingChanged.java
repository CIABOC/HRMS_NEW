package lk.gov.ciaboc.hrms.common;

/** Published when postings, posts or adverts change, so that the vacancy register is brought up to date after commit. */
public record StaffingChanged(String cause) {}
