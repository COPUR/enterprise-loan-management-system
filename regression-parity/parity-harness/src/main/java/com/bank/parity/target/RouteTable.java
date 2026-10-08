package com.bank.parity.target;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Operation id to {@link Route}, per target ({@code routes/monolith.yaml}, {@code routes/services.yaml}). */
public final class RouteTable {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Model(String target, Map<String, Route> operations) {
    }

    private final String target;
    private final Map<String, Route> routes;

    private RouteTable(String target, Map<String, Route> routes) {
        this.target = target;
        this.routes = new TreeMap<>(routes);
    }

    public static RouteTable of(String target, Map<String, Route> routes) {
        return new RouteTable(target, routes);
    }

    public static RouteTable load(Path yaml) {
        try {
            Model model = new ObjectMapper(new YAMLFactory()).readValue(yaml.toFile(), Model.class);
            return new RouteTable(model.target(), model.operations() == null ? Map.of() : model.operations());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read routes " + yaml, e);
        }
    }

    public String target() {
        return target;
    }

    public Optional<Route> route(String operation) {
        return Optional.ofNullable(routes.get(operation));
    }

    public Map<String, Route> all() {
        return routes;
    }
}
