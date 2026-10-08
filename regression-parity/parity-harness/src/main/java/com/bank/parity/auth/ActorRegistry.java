package com.bank.parity.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class ActorRegistry {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Model(Map<String, Actor> actors) {
    }

    private final Map<String, Actor> actors;

    public ActorRegistry(Map<String, Actor> actors) {
        this.actors = Map.copyOf(actors);
    }

    public static ActorRegistry load(Path yaml) {
        try {
            Model model = new ObjectMapper(new YAMLFactory()).readValue(yaml.toFile(), Model.class);
            Map<String, Actor> named = new HashMap<>();
            model.actors().forEach((name, a) -> named.put(name,
                    new Actor(name, a.roles(), a.subject(), a.subjectVariable(), a.clientId(), a.anonymous())));
            return new ActorRegistry(named);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read actors " + yaml, e);
        }
    }

    public Actor actor(String name) {
        Actor actor = actors.get(name);
        if (actor == null) {
            throw new IllegalArgumentException("unknown actor '" + name + "'");
        }
        return actor;
    }

    public Map<String, Actor> all() {
        return actors;
    }
}
