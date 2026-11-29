# 0004: Module structure

**Status:** accepted, 29 Nov 2026

Follows the master specification's module list. A module is created when its step begins, so
the build never carries empty modules.

| Module | Kind | Step |
| --- | --- | --- |
| `:app` | app | 1.1 |
| `:core:domain` | pure Kotlin: models, accounting, validation, use cases, repository interfaces | 1.1 |
| `:core:security` | Keystore key management, biometric lock | 1.1 |
| `:core:database` | Room + SQLCipher | 1.1 |
| `:core:data` | repository implementations | 1.2 |
| `:core:ui` | shared Compose components (not in the spec; avoids duplication across features) | 1.3 |
| `:feature:dashboard`, `:feature:transactions`, `:feature:income`, `:feature:accounts`, `:feature:categories`, `:feature:analytics`, `:feature:settings` | features | 1.3–1.7 |
| `:feature:budgets` | feature | Phase 3 (placeholder tab in Phase 1) |
| `:core:parser`, `:capture`, `:import` | automation | Phase 2 |

The earlier `:core:model` module was folded into `:core:domain`, as in standard Clean Architecture.
