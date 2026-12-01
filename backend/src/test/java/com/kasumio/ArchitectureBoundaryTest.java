package com.kasumio;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.kasumio", importOptions = ImportOption.DoNotIncludeTests.class)
public class ArchitectureBoundaryTest {

    @ArchTest
    static final ArchRule admin_must_not_access_other_module_repositories =
            noClasses()
                    .that().resideInAPackage("com.kasumio.admin..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.kasumio.user..",
                            "com.kasumio.student..",
                            "com.kasumio.evidence..",
                            "com.kasumio.opportunity..",
                            "com.kasumio.assessment..",
                            "com.kasumio.organization..",
                            "com.kasumio.connection..",
                            "com.kasumio.discovery..",
                            "com.kasumio.agent..",
                            "com.kasumio.action..",
                            "com.kasumio.goal..",
                            "com.kasumio.skill.."
                    )
                    .andShould().haveSimpleNameEndingWith("Repository")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule domain_modules_must_not_depend_on_admin_web_or_internal =
            noClasses()
                    .that().resideOutsideOfPackage("com.kasumio.admin..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("com.kasumio.admin.web..", "com.kasumio.admin.internal..")
                    .allowEmptyShould(true);
}
