package com.enterprise.openfinance.connect;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Connect image runs as a numeric non-root user and keeps the plugin readable for the arbitrary
 * uid, gid 0 that OpenShift restricted-v2 assigns; no manifest pins runAsUser or fsGroup
 * (Principles 8 items 2-3, HLD 28, ADR-015 Consequences).
 */
class ConnectImageContractTest {

    private static final Path DOCKERFILE = ConnectorConfigs.repositoryRoot()
            .resolve("integration-context/kafka-connect-open-finance-smt/Dockerfile");
    private static final String PLUGIN_DIRECTORY = "/kafka/connect/openfinance";

    private static List<Instruction> finalStage;

    @BeforeAll
    static void parseFinalStage() throws IOException {
        List<Instruction> instructions = instructions(Files.readAllLines(DOCKERFILE));
        int lastFrom = IntStream.range(0, instructions.size())
                .filter(index -> instructions.get(index).keyword().equals("FROM"))
                .max()
                .orElseThrow(() -> new AssertionError("Dockerfile has no FROM instruction"));
        finalStage = instructions.subList(lastFrom + 1, instructions.size());
    }

    /**
     * The kubelet can verify runAsNonRoot only for a numeric user; a user name such as
     * {@code kafka} makes the pod fail to start.
     */
    @Test
    void connectImageDeclaresNumericNonRootUser() {
        List<String> users = finalStage.stream()
                .filter(instruction -> instruction.keyword().equals("USER"))
                .map(Instruction::arguments)
                .toList();

        assertThat(users).as("USER instructions in the final stage").isNotEmpty();
        assertThat(users.get(users.size() - 1))
                .as("final USER: a positive numeric uid without a pinned group")
                .matches("[1-9][0-9]*");
    }

    @Test
    void pluginDirectoryIsGroupZeroReadable() {
        List<String> runs = arguments("RUN");
        List<String> copies = arguments("COPY");

        assertThat(runs).anySatisfy(run -> assertThat(run).contains("chgrp -R 0 " + PLUGIN_DIRECTORY));
        assertThat(copies).singleElement().satisfies(copy -> assertThat(copy)
                .startsWith("--chown=1001:0 ")
                .endsWith(" " + PLUGIN_DIRECTORY + "/"));
        int copy = indexOf("COPY", "");
        int groupPermissions = indexOf("RUN", "chmod -R g=u " + PLUGIN_DIRECTORY);
        assertThat(groupPermissions).as("chmod -R g=u after the plugin COPY").isGreaterThan(copy);
    }

    private static List<String> arguments(String keyword) {
        return finalStage.stream()
                .filter(instruction -> instruction.keyword().equals(keyword))
                .map(Instruction::arguments)
                .toList();
    }

    private static int indexOf(String keyword, String fragment) {
        return IntStream.range(0, finalStage.size())
                .filter(index -> finalStage.get(index).keyword().equals(keyword)
                        && finalStage.get(index).arguments().contains(fragment))
                .findFirst()
                .orElse(-1);
    }

    /** Dockerfile instructions with comments dropped and backslash continuations joined. */
    private static List<Instruction> instructions(List<String> lines) {
        List<Instruction> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.strip();
            if (current.isEmpty() && (trimmed.isEmpty() || trimmed.startsWith("#"))) {
                continue;
            }
            if (trimmed.endsWith("\\")) {
                current.append(trimmed, 0, trimmed.length() - 1).append(' ');
                continue;
            }
            current.append(trimmed);
            String[] parts = current.toString().strip().split("\\s+", 2);
            result.add(new Instruction(parts[0].toUpperCase(Locale.ROOT), parts.length == 2 ? parts[1].strip() : ""));
            current.setLength(0);
        }
        return result;
    }

    private record Instruction(String keyword, String arguments) {
    }
}
