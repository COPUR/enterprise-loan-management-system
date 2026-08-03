package com.enterprise.openfinance.application.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@Tag("architecture")
class OpenFinanceApplicationArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .importPackages("com.enterprise.openfinance");

    @Test
    void applicationMustUsePortsInsteadOfInfrastructureAdapters() {
        noClasses()
                .that().resideInAPackage("com.enterprise.openfinance..application..")
                .should().dependOnClassesThat().resideInAPackage(
                        "com.enterprise.openfinance..infrastructure.."
                )
                .because("application services orchestrate domain ports, never concrete adapters")
                .check(CLASSES);
    }
}
