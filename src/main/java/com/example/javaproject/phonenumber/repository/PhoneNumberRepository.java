package com.example.javaproject.phonenumber.repository;

import com.example.javaproject.entity.PhoneNumber;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for normalized phone numbers.
 */
public interface PhoneNumberRepository extends JpaRepository<PhoneNumber, Long> {

    /**
     * Finds and locks a phone-number row by its normalized E.164 value.
     *
     * @param normalizedNumber normalized E.164 number
     * @return the locked phone-number row, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select phone from PhoneNumber phone where phone.normalizedNumber = :normalizedNumber")
    Optional<PhoneNumber> findByNormalizedNumberForUpdate(
            @Param("normalizedNumber") String normalizedNumber
    );

    /**
     * Inserts a phone number unless it already exists. Unlike a plain insert, two transactions adding
     * the same new number at once do not fail: the second waits for the first to commit and then
     * inserts nothing. Afterwards the row exists and can be locked with
     * {@link #findByNormalizedNumberForUpdate(String)}.
     *
     * @param normalizedNumber normalized E.164 number
     * @param createdAt creation time to store if the row is inserted
     * @return 1 if the row was inserted, 0 if it already existed
     */
    @Modifying
    @Query(value = """
            INSERT INTO phone_number (normalized_number, created_at)
            VALUES (:normalizedNumber, :createdAt)
            ON CONFLICT (normalized_number) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("normalizedNumber") String normalizedNumber, @Param("createdAt") Instant createdAt);

    /**
     * Finds and locks a phone-number row by its identifier.
     *
     * @param id phone-number identifier
     * @return the locked phone-number row, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select phone from PhoneNumber phone where phone.id = :id")
    Optional<PhoneNumber> findByIdForUpdate(@Param("id") Long id);

    /**
     * Returns phone-number identifiers in stable order for batch recalculation.
     *
     * @return all phone-number identifiers ordered by id
     */
    @Query("select phone.id from PhoneNumber phone order by phone.id")
    List<Long> findAllIds();
}
