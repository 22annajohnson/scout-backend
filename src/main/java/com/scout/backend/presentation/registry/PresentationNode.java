package com.scout.backend.presentation.registry;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Common typed body-node boundary; context schemas still constrain actions and resource bindings. */
public interface PresentationNode {
    String id();
    @JsonProperty("item") String item();
    @JsonProperty("version") default int version() { return 1; }
}
