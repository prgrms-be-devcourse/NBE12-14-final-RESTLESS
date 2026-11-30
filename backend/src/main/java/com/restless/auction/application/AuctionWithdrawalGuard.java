package com.restless.auction.application;

import com.restless.auction.domain.AuctionStatus;
import com.restless.auction.infrastructure.AuctionRepository;
import com.restless.member.application.WithdrawalGuard;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Prevents withdrawal while the member is selling an active auction. */
@Component
@RequiredArgsConstructor
public class AuctionWithdrawalGuard implements WithdrawalGuard {
    private final AuctionRepository auctions;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasActiveParticipation(Long userId) {
        return auctions.existsBySellerUserIdAndStatusIn(userId, List.of(AuctionStatus.SCHEDULED, AuctionStatus.OPEN));
    }
}
