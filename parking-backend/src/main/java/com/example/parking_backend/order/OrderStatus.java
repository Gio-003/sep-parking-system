package com.example.parking_backend.order;

/**
 * Status porudžbine (parking naloga).
 * <ul>
 *   <li>CREATED: sačuvana, PSP još nije potvrdio init (ili nije bio dostupan)</li>
 *   <li>PENDING: PSP je napravio transakciju, kupac plaća</li>
 *   <li>PAID: plaćanje je uspelo i sesija je aktivirana</li>
 *   <li>FAILED: plaćanje odbijeno, greška ili porudžbina napuštena</li>
 *   <li>EXPIRED: rok za plaćanje je istekao</li>
 *   <li>REFUND_PENDING: plaćanje je uspelo, ali sesija nije mogla da se aktivira (refundacija je KO)</li>
 *   <li>REFUNDED: novac je vraćen (KO)</li>
 * </ul>
 */
public enum OrderStatus {
    CREATED,
    PENDING,
    PAID,
    FAILED,
    EXPIRED,
    REFUND_PENDING,
    REFUNDED;

    /** ishod plaćanja je poznat; status se dalje menja samo refundacijom */
    public boolean isFinal() {
        return this != CREATED && this != PENDING;
    }
}
