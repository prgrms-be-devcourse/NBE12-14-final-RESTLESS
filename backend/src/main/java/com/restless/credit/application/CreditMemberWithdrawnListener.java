package com.restless.credit.application;

import com.restless.member.application.MemberWithdrawnEvent;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class CreditMemberWithdrawnListener {
    private final CreditWalletService wallets;
    private final Clock clock;

    /** Core credit state stays synchronous in the withdrawal transaction so a failure rolls back withdrawal and token revocation. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onMemberWithdrawn(MemberWithdrawnEvent event) {
        wallets.forfeitOnWithdrawal(event.userId(), clock.instant());
    }
}
