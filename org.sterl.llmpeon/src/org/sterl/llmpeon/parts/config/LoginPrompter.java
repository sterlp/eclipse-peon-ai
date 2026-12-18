package org.sterl.llmpeon.parts.config;

import java.util.function.Consumer;

@FunctionalInterface
public interface LoginPrompter {
    void ask(String server, Consumer<Boolean> answer);
}
