package com.restless.credit.application;

import com.restless.credit.domain.CreditChargeStatus;
import com.restless.credit.infrastructure.CreditChargeRepository;
import com.restless.member.application.WithdrawalGuard;
import com.restless.payment.application.PaymentLookup;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Prevents withdrawal while credit bids or charge payments are unsettled. */
@Component
@RequiredArgsConstructor
public class CreditWithdrawalGuard implements WithdrawalGuard {
    private static final Set<String> UNRESOLVED_PAYMENT_STATUSES =
            Set.of("PROCESSING", "UNKNOWN", "CANCEL_PENDING", "CANCEL_UNKNOWN");

    private final CreditWalletService wallets;
    private final CreditChargeRepository charges;
    private final PaymentLookup payments;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasActiveParticipation(Long userId) {
        // This locks by wallet PK before MemberService updates the user row, matching bid's wallet -> member-FK order.
        if (wallets.hasReservedForWithdrawal(userId)) return true;
        if (charges.existsByUserIdAndStatus(userId, CreditChargeStatus.REFUND_PENDING)) return true;
        return charges.findIdsByUserId(userId).stream()
                .map(chargeId -> payments.latest("CREDIT_CHARGE", chargeId, userId))
                .flatMap(java.util.Optional::stream)
                .anyMatch(payment -> UNRESOLVED_PAYMENT_STATUSES.contains(payment.status()));
    }
}
