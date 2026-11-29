# 0002: Don't store original message text

**Status:** accepted, 29 Nov 2026

SMS and notification text is parsed in memory and discarded. We store the parsed fields, the
sender ID or app package, and a one-way fingerprint (hash) so the same message is not processed
twice.

The only exception is `transactions.review_snippet`: a masked excerpt (account numbers and other
digits masked) kept while a detection waits in the review queue, so the user can judge it. It is
cleared when the review is resolved and is never kept for confirmed transactions.

Consequences: we cannot re-parse old messages with an improved parser from stored text. If that
is needed, the capture module can re-read the SMS inbox (with permission) instead.
