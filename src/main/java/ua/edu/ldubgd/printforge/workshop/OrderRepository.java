package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

interface OrderRepository extends JpaRepository<PrintOrder, Long> {
    String FILTER = """
            from PrintOrder o join o.owner a join o.material m
            where (:operator = true or a.email = :email)
              and (:allStatuses = true or o.status = :status)
              and (locate(:query, lower(o.title)) > 0
                   or locate(:query, lower(a.displayName)) > 0
                   or locate(:query, lower(m.name)) > 0)
            """;

    @EntityGraph(attributePaths = {"owner", "material"})
    @Query(value = "select o " + FILTER, countQuery = "select count(o) " + FILTER)
    Page<PrintOrder> search(String email, boolean operator, String query, boolean allStatuses,
                            OrderStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"owner", "material"})
    Optional<PrintOrder> findDetailedById(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PrintOrder o where o.id = :id")
    Optional<PrintOrder> lockById(long id);

    boolean existsByMaterialId(long materialId);
    long countByStatus(OrderStatus status);
    long countByOwnerEmailAndStatus(String email, OrderStatus status);
}
