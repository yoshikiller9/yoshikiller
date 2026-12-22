package com.yoshikiller.excel;

import java.util.Objects;
import java.util.regex.Pattern;

public final class ColumnRule {

    private final String header;
    private final ColumnType type;
    private final boolean required;
    private final int maxLength;
    private final Pattern pattern;

    private ColumnRule(Builder b) {
        this.header = Objects.requireNonNull(b.header, "header");
        this.type = b.type;
        this.required = b.required;
        this.maxLength = b.maxLength;
        this.pattern = b.pattern;
    }

    public static Builder of(String header) {
        return new Builder(header);
    }

    public String header() {
        return header;
    }

    public ColumnType type() {
        return type;
    }

    public boolean required() {
        return required;
    }

    public int maxLength() {
        return maxLength;
    }

    public Pattern pattern() {
        return pattern;
    }

    public static final class Builder {
        private final String header;
        private ColumnType type = ColumnType.STRING;
        private boolean required;
        private int maxLength = -1;
        private Pattern pattern;

        private Builder(String header) {
            this.header = header;
        }

        public Builder type(ColumnType type) {
            this.type = Objects.requireNonNull(type);
            return this;
        }

        public Builder required() {
            this.required = true;
            return this;
        }

        public Builder maxLength(int maxLength) {
            this.maxLength = maxLength;
            return this;
        }

        public Builder pattern(String regex) {
            this.pattern = Pattern.compile(regex);
            return this;
        }

        public ColumnRule build() {
            return new ColumnRule(this);
        }
    }
}
