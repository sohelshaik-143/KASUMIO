package com.kasumio.assessment;

import com.kasumio.assessment.judge.CodeJudge;
import com.kasumio.assessment.judge.JudgeStatus;
import com.kasumio.assessment.judge.JudgeSubmissionRequest;
import com.kasumio.assessment.judge.JudgeVerdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Isolated Multi-Language Code Execution Engine.
 *
 * Delegates all candidate code execution to an external isolated {@link CodeJudge}
 * (e.g., Judge0 container with restricted credentials and network access) and
 * fails closed when no isolated judge is configured. Local host process execution
 * is intentionally prohibited.
 */
@Service
public class IsolatedCodeExecutionEngine {

    private static final Logger log = LoggerFactory.getLogger(IsolatedCodeExecutionEngine.class);
    private static final long DEFAULT_TIMEOUT_MS = 4000;

    private final CodeJudge codeJudge;

    public IsolatedCodeExecutionEngine(CodeJudge codeJudge) {
        this.codeJudge = codeJudge;
    }

    public boolean isEnabled() {
        return codeJudge != null && codeJudge.isAvailable();
    }

    public static class ExecutionResult {
        private final boolean success;
        private final boolean compilationError;
        private final String compilationOutput;
        private final String stdout;
        private final String stderr;
        private final long executionTimeMs;
        private final long memoryUsedKb;
        private final boolean timedOut;
        private final int exitCode;

        public ExecutionResult(boolean success, boolean compilationError, String compilationOutput,
                               String stdout, String stderr, long executionTimeMs, long memoryUsedKb,
                               boolean timedOut, int exitCode) {
            this.success = success;
            this.compilationError = compilationError;
            this.compilationOutput = compilationOutput;
            this.stdout = stdout;
            this.stderr = stderr;
            this.executionTimeMs = executionTimeMs;
            this.memoryUsedKb = memoryUsedKb;
            this.timedOut = timedOut;
            this.exitCode = exitCode;
        }

        public boolean isSuccess() { return success; }
        public boolean isCompilationError() { return compilationError; }
        public String getCompilationOutput() { return compilationOutput; }
        public String getStdout() { return stdout; }
        public String getStderr() { return stderr; }
        public long getExecutionTimeMs() { return executionTimeMs; }
        public long getMemoryUsedKb() { return memoryUsedKb; }
        public boolean isTimedOut() { return timedOut; }
        public int getExitCode() { return exitCode; }
    }

    /**
     * Executes candidate code via the configured isolated {@link CodeJudge}.
     * Fails closed if no isolated external judge is available.
     */
    public ExecutionResult execute(String language, String code, String stdin, long timeoutMs) {
        if (language == null || code == null) {
            return new ExecutionResult(false, true, "Language and code must be provided", "", "", 0, 0, false, -1);
        }

        if (codeJudge != null && codeJudge.isAvailable()) {
            long effectiveTimeout = timeoutMs > 0 ? Math.min(timeoutMs, 8000) : DEFAULT_TIMEOUT_MS;
            JudgeVerdict verdict = codeJudge.execute(
                    new JudgeSubmissionRequest(language, code, stdin, null, effectiveTimeout, 256 * 1024, 32 * 1024)
            );
            boolean isCompile = verdict.getStatus() == JudgeStatus.COMPILATION_ERROR;
            boolean isTimeout = verdict.getStatus() == JudgeStatus.TIME_LIMIT_EXCEEDED;
            boolean success = verdict.getStatus() != JudgeStatus.COMPILATION_ERROR
                    && verdict.getStatus() != JudgeStatus.SYSTEM_ERROR
                    && verdict.getStatus() != JudgeStatus.DISABLED;
            return new ExecutionResult(
                    success,
                    isCompile,
                    verdict.getCompileOutput() != null ? verdict.getCompileOutput() : "",
                    verdict.getStdout() != null ? verdict.getStdout() : "",
                    verdict.getStderr() != null ? verdict.getStderr() : "",
                    verdict.getExecutionTimeMs(),
                    verdict.getMemoryUsedKb(),
                    isTimeout,
                    isCompile ? 1 : 0
            );
        }

        log.info("Code execution rejected: no isolated external CodeJudge is available");
        return new ExecutionResult(
                false,
                true,
                "Isolated external code judge is required in this environment.",
                "",
                "Code execution is currently unavailable without an external sandbox.",
                0,
                0,
                false,
                503
        );
    }
}
