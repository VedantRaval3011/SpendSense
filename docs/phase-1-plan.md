# Phase 1 plan

Phase 1 delivers a useful app **without any SMS or notification permission**: manual entry,
CSV statement import, deduplication, merchant clean-up, category correction and a review queue.
Each step ends with green CI and a test APK.

| Step | Scope | Tests |
| --- | --- | --- |
| 1 ✔ | Project structure, Gradle convention plugins, CI, domain model, encrypted Room database, foundation screen | Model invariants, money parsing, key storage, DAO queries, spending maths |
| 2 | `:core:domain`: merchant normaliser, deduplication engine, rule-based categoriser | Dedup across sources, time windows, reference numbers, refunds vs expenses; merchant alias cases |
| 3 | `:core:data` repositories, manual add/edit, transaction list and detail, monthly summary | Repository tests with fakes, ViewModel tests |
| 4 | CSV statement import (file picker, column mapping, import report) and review queue | Import of sample bank CSVs, duplicate skipping on re-import, review transitions |
| 5 | Category correction with "apply to this merchant", merchant rename/merge, app lock | Correction propagation, user choices never overwritten |

Phase 2 adds the capture module (SMS for the sideload/`full` flavor first, notifications from an
allowlist of payment apps), the permission disclosure screens and the Play `play` flavor.
