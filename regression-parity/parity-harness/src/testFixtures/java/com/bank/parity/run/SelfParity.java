package com.bank.parity.run;

/**
 * Test fixture for the oracles' self-parity runs (the "service" side is a copy of the monolith): the run without
 * the checks that belong to a real services side ({@code sameAs}, {@code expectServiceEvents}, the services-side
 * read-back ignores). Lives in the test fixtures, not the harness API, so no CLI flag or caller can produce a
 * report with those checks off (round-12 re-check, r5).
 */
public final class SelfParity {

    private SelfParity() {
    }

    /** @return the same run, as {@link ParityRun#selfParity()} */
    public static ParityRun of(ParityRun run) {
        return run.selfParity();
    }
}
