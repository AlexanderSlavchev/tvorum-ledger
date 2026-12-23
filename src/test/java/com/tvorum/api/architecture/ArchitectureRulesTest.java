package com.tvorum.api.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * The architecture rules, as tests.
 *
 * <p>The subset of the platform's rules that applies to this module. They exist
 * because boundaries written down in a document did not hold: a rule that is
 * not executable is not a rule.
 */
class ArchitectureRulesTest {

    private static final String ROOT = "com.tvorum.api";

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
    }

    @Test
    @DisplayName("domain must not depend on Spring")
    void domainDoesNotDependOnSpring() {
        // Spring in the domain layer means the model cannot be instantiated or
        // reasoned about without a container. JPA is a separate argument: the
        // entities are the persistence model here, so it is deliberately not
        // asserted.
        ArchRule rule = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("org.springframework.stereotype..",
                        "org.springframework.data..",
                        "org.springframework.web..");

        rule.check(classes);
    }

    @Test
    @DisplayName("dependencies point inwards: domain depends on neither application nor infrastructure")
    void domainDependsOnNothingOutward() {
        ArchRule noApplication = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAPackage("..application..")
                .because("the domain must not know who orchestrates it");

        ArchRule noInfrastructure = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                .because("the domain must not know how it is persisted");

        noApplication.check(classes);
        noInfrastructure.check(classes);
    }

    @Test
    @DisplayName("the ledger reaches the payment context only through its anti-corruption layer")
    void ledgerTouchesPaymentOnlyThroughTheAcl() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..ledger..")
                .and().resideOutsideOfPackage("..ledger.infrastructure.acl..")
                .should().dependOnClassesThat().resideInAPackage("..payment..")
                .because("no wallet may leak into the ledger's model; it asks for balances and nothing else");

        rule.check(classes);
    }
}
