package com.restless.credit.infrastructure;

import com.restless.credit.domain.CreditWithdrawal;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CreditWithdrawalRepository extends JpaRepository<CreditWithdrawal, Long> {
    Optional<CreditWithdrawal> findByUserIdAndRequestKey(Long userId, String requestKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from CreditWithdrawal w where w.userId = :userId and w.requestKey = :requestKey")
    Optional<CreditWithdrawal> findByUserIdAndRequestKeyForUpdate(
            @Param("userId") Long userId, @Param("requestKey") String requestKey);
}
