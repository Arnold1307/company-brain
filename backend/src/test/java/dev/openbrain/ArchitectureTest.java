package dev.openbrain;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import archfixtures.ScopeParameterFixtures;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.GitProcess;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.stereotype.Controller;

@AnalyzeClasses(packages = "dev.openbrain")
class ArchitectureTest {

    @Test
    void modulesAreValid() {
        ApplicationModules.of(OpenBrainApplication.class).verify();
    }

    /** The rule below catches every binder annotation on a scope parameter and leaves the plain parameter alone. */
    @Test
    void scopeParameterRuleRefusesBoundScopes() {
        JavaClasses fixtures = new ClassFileImporter()
                .importClasses(
                        ScopeParameterFixtures.BodyBound.class,
                        ScopeParameterFixtures.ModelBound.class,
                        ScopeParameterFixtures.ParamBound.class,
                        ScopeParameterFixtures.Resolved.class);
        List<String> violations =
                accessScopeOnlyFromResolver.evaluate(fixtures).getFailureReport().getDetails();
        assertThat(violations).hasSize(3);
        assertThat(String.join("\n", violations))
                .contains("BodyBound.body", "ModelBound.model", "ParamBound.param")
                .doesNotContain("Resolved.resolved");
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

    /**
     * A controller gets its {@link AccessScope} only from the argument resolver (the GitLab check): a scope parameter
     * must carry no annotation, so no binder ({@code @RequestBody}, {@code @ModelAttribute}, {@code @RequestParam}, ...)
     * can build one from request data.
     */
    @ArchTest
    static final ArchRule accessScopeOnlyFromResolver = methods()
            .that().areDeclaredInClassesThat().areMetaAnnotatedWith(Controller.class)
            .should(new ArchCondition<JavaMethod>("take AccessScope only as an unannotated parameter") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    for (JavaParameter parameter : method.getParameters()) {
                        if (parameter.getRawType().isEquivalentTo(AccessScope.class)
                                && !parameter.getAnnotations().isEmpty()) {
                            events.add(SimpleConditionEvent.violated(
                                    method, method.getFullName() + " binds AccessScope with an annotation"));
                        }
                    }
                }
            });

    @ArchTest
    static final ArchRule controllersUseUseCasesOnly = noClasses().that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAPackage("..adapter.out..");

    /**
     * Only the Vault proposal publisher may call {@link GitProcess#runWrite}; the {@code demo} module builds local bare
     * repositories under {@code <data>/demo-remotes} only when the {@code demo} profile is active.
     */
    @ArchTest
    static final ArchRule onlyVaultPublisherMayWrite = noClasses()
            .that().doNotHaveFullyQualifiedName("dev.openbrain.proposals.adapter.out.GitVaultProposalPublisher")
            .and().resideOutsideOfPackage("..demo..")
            .should().callMethod(GitProcess.class, "runWrite", java.nio.file.Path.class, String.class, List.class, java.util.Map.class);

    @ArchTest
    static final ArchRule nonDemoModulesMustNotDependOnDemo = noClasses()
            .that().resideOutsideOfPackage("..demo..")
            .should().dependOnClassesThat().resideInAPackage("..demo..");
}
