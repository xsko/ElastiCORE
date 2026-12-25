package io.elasticore.sample.petstore;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.sample.petstore.refdata.domain.model.Step;
import io.elasticore.sample.petstore.refdata.domain.model.StepNumber;
import io.elasticore.sample.petstore.refdata.domain.model.Task;
import io.elasticore.sample.petstore.refdata.domain.model.Urgency;
import io.elasticore.sample.petstore.refdata.domain.model.UrgencyLevel;
import io.elasticore.sample.petstore.refdata.infrastructure.persistence.StepRepository;
import io.elasticore.sample.petstore.refdata.infrastructure.persistence.TaskRepository;
import io.elasticore.sample.petstore.refdata.infrastructure.persistence.UrgencyRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.function.Supplier;
import org.hibernate.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rows keyed by a constant of an enumeration, which the column has by its code, on whichever database the test runs. What
 * Hibernate asks of a key's type is each database's own: PostgreSQL loads several rows by an array of their keys, and an
 * application with such a key did not start there while everything was well on H2.
 */
class EnumKeyCheck {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    EntityManager em;

    @Autowired
    UrgencyRepository urgencies;

    @Autowired
    StepRepository steps;

    @Autowired
    TaskRepository tasks;

    void liveByTheirCodes() {
        List<Long> made = in(() -> {
            urgencies.saveAllAndFlush(List.of(urgency(UrgencyLevel.HIGH, 1), urgency(UrgencyLevel.LOW, 7)));
            steps.saveAllAndFlush(List.of(step(StepNumber.INTAKE, "take in"), step(StepNumber.REVIEW, "look at")));
            Task first = task("call", UrgencyLevel.HIGH, StepNumber.REVIEW);
            Task second = task("file", UrgencyLevel.LOW, StepNumber.INTAKE);
            tasks.saveAllAndFlush(List.of(first, second));
            return List.of(first.getTaskId(), second.getTaskId());
        });
        try {
            assertThat(jdbc.queryForList("SELECT grade FROM ref_urgency ORDER BY days", String.class))
                    .containsExactly("HGH", "LOW");
            assertThat(jdbc.queryForList("SELECT step_no FROM ref_step ORDER BY step_no", Integer.class))
                    .containsExactly(10, 20);
            assertThat(jdbc.queryForObject("SELECT urgency_grade FROM ref_task WHERE title = 'call'", String.class))
                    .isEqualTo("HGH");

            in(() -> assertThat(
                            urgencies.findById(UrgencyLevel.LOW).orElseThrow().getDays())
                    .isEqualTo(7));
            in(() -> assertThat(steps.findById(StepNumber.REVIEW).orElseThrow().getName())
                    .isEqualTo("look at"));
            severalAtOnce();
            askedByTheConstant(made.get(0));
        } finally {
            in(() -> {
                tasks.deleteAllById(made);
                urgencies.deleteAllById(List.of(UrgencyLevel.values()));
                steps.deleteAllById(List.of(StepNumber.values()));
                return null;
            });
        }
        in(() -> assertThat(urgencies.findById(UrgencyLevel.HIGH)).isEmpty());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ref_step", Integer.class))
                .isZero();
    }

    private void severalAtOnce() {
        List<UrgencyLevel> levels = List.of(UrgencyLevel.values());
        List<StepNumber> numbers = List.of(StepNumber.values());
        in(() -> assertThat(urgencies.findAllById(levels)).hasSize(2));
        in(() -> assertThat(
                        em.unwrap(Session.class).byMultipleIds(Urgency.class).multiLoad(levels))
                .extracting(Urgency::getGrade)
                .containsExactlyElementsOf(levels));
        in(() -> assertThat(em.unwrap(Session.class).byMultipleIds(Step.class).multiLoad(numbers))
                .extracting(Step::getStepNo)
                .containsExactlyElementsOf(numbers));
        // What the tasks refer to, the two of each in one query.
        in(() -> {
            em.unwrap(Session.class).setFetchBatchSize(10);
            List<Task> all = em.createQuery("select t from Task t order by t.title", Task.class)
                    .getResultList();
            assertThat(all).extracting(t -> t.getUrgency().getDays()).containsExactly(1, 7);
            return assertThat(all).extracting(t -> t.getStep().getName()).containsExactly("look at", "take in");
        });
    }

    private void askedByTheConstant(Long call) {
        String high = UrgencyLevel.class.getName() + ".HIGH";
        String review = StepNumber.class.getName() + ".REVIEW";
        for (String condition : new String[] {
            "t.urgency.grade = " + high,
            "t.step.stepNo = " + review,
            "t.urgency.grade in (" + high + ")",
            "t.step.stepNo >= " + review
        }) {
            in(() -> assertThat(em.createQuery("select t.taskId from Task t where " + condition, Long.class)
                            .getResultList())
                    .as(condition)
                    .containsExactly(call));
        }
        in(() -> assertThat(em.createQuery("select u.days from Urgency u where u.grade in :levels", Integer.class)
                        .setParameter("levels", List.of(UrgencyLevel.HIGH))
                        .getResultList())
                .containsExactly(1));
    }

    private static Urgency urgency(UrgencyLevel grade, int days) {
        Urgency one = new Urgency();
        one.setGrade(grade);
        one.creation().setDays(days);
        return one;
    }

    private static Step step(StepNumber number, String name) {
        Step one = new Step();
        one.setStepNo(number);
        one.creation().setName(name);
        return one;
    }

    private Task task(String title, UrgencyLevel level, StepNumber number) {
        Task one = new Task();
        one.creation().setTitle(title);
        one.creation().setUrgency(urgencies.getReferenceById(level));
        one.creation().setStep(steps.getReferenceById(number));
        return one;
    }

    /** In a persistence context of its own: what is read comes from the database. */
    private <T> T in(Supplier<T> work) {
        return new TransactionTemplate(transactions).execute(status -> work.get());
    }
}
