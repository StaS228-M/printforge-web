package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

interface MaterialRepository extends JpaRepository<Material, Long> {
    @Query("select distinct m from Material m left join fetch m.printers order by m.name")
    List<Material> findCatalog();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Material m where m.id = :id")
    Optional<Material> lockById(long id);

    boolean existsByNameIgnoreCase(String name);
    boolean existsByNameIgnoreCaseAndIdNot(String name, long id);

    @Query("select count(p) > 0 from Material m join m.printers p where m.id = :materialId and p.id = :printerId")
    boolean supports(long materialId, long printerId);
}
