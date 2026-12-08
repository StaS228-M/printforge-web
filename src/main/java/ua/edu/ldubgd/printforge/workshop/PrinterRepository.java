package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

interface PrinterRepository extends JpaRepository<Printer, Long> {
    List<Printer> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCase(String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Printer p where p.id = :id")
    Optional<Printer> lockById(long id);
}
