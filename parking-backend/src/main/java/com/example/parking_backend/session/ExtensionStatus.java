package com.example.parking_backend.session;

/**
 * Status produženja parking sesije (KO).
 * <ul>
 *   <li>PENDING: čeka ishod plaćanja; po sesiji najviše jedno (parcijalni unique indeks)</li>
 *   <li>APPLIED: plaćanje je uspelo i sesija je produžena od {@code baseEndAt}</li>
 *   <li>FAILED: plaćanje nije uspelo, isteklo ili je otkazano; plaćeno vreme sesije ostaje</li>
 *   <li>REFUND_PENDING: plaćanje je uspelo, ali produženje ne može da se primeni</li>
 *   <li>REFUNDED: novac je vraćen istim načinom plaćanja</li>
 * </ul>
 */
public enum ExtensionStatus {
    PENDING,
    APPLIED,
    FAILED,
    REFUND_PENDING,
    REFUNDED
}
