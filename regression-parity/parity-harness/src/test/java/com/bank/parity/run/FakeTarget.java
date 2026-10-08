package com.bank.parity.run;

import com.bank.parity.target.Exchange;
import com.bank.parity.target.RequestExtras;
import com.bank.parity.target.Target;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Scripted target: each operation answers with a status and a body built from the rendered path params. */
final class FakeTarget implements Target {

    record Call(String operation, String actor, Map<String, String> pathParams, JsonNode body, RequestExtras extras) { }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final String name;
    private final Map<String, Function<Call, Exchange>> handlers = new HashMap<>();
    final List<Call> calls = new ArrayList<>();

    FakeTarget(String name) {
        this.name = name;
    }

    FakeTarget on(String operation, int status, String body) {
        handlers.put(operation, call -> Exchange.of(status, json(body)));
        return this;
    }

    FakeTarget on(String operation, Function<Call, Exchange> handler) {
        handlers.put(operation, handler);
        return this;
    }

    static JsonNode json(String raw) {
        try {
            return raw == null ? null : MAPPER.readTree(raw);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Exchange execute(String operation, String actor, Map<String, String> renderedPathParams,
                            JsonNode renderedBody, Map<String, JsonNode> variables) {
        return execute(operation, actor, renderedPathParams, renderedBody, variables, RequestExtras.NONE);
    }

    @Override
    public Exchange execute(String operation, String actor, Map<String, String> renderedPathParams,
                            JsonNode renderedBody, Map<String, JsonNode> variables, RequestExtras extras) {
        Call call = new Call(operation, actor, renderedPathParams, renderedBody, extras);
        calls.add(call);
        Function<Call, Exchange> handler = handlers.get(operation);
        return handler == null ? Exchange.notRunnable("no route for " + operation) : handler.apply(call);
    }
}
