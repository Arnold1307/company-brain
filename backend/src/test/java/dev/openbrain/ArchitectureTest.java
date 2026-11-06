package dev.openbrain;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

@AnalyzeClasses(packages = "dev.openbrain")
class ArchitectureTest {

    @Test
    void modulesAreValid() {
        ApplicationModules.of(OpenBrainApplication.class).verify();
    }

    @ArchTest
    static final ArchRule domainIsPure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "..adapter..", "java.sql..");

    /** The plain PAT is handed out only inside identity and to proposals (the push with the person's token). */
    @ArchTest
    static final ArchRule plainPatOnlyForIdentityAndProposals = noClasses()
            .that().resideOutsideOfPackages("dev.openbrain.identity..", "dev.openbrain.proposals..")
            .should().callMethod(PatVault.class, "patOf", UserId.class);

    @ArchTest
    static final ArchRule controllersUseUseCasesOnly = noClasses().that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAPackage("..adapter.out..");
}
