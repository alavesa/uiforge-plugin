# ADR 0010: Renameable working name

## Context
"UIForge" is a working name.

## Decision
The name lives in exactly two places: `gradle.properties` (`uiforge.name`, used by the build for the jar and
`paper-plugin.yml`) and `core/.../Brand.java` (`NAME`, from which `ID`, `NAMESPACE`, permission roots and
resource keys derive). Java packages stay `dev.uiforge.*`; package names are not user-visible and renaming them
would be churn without benefit.

## Consequences
- Renaming = edit two lines, rebuild. A unit test asserts the namespace is a valid resource location.
