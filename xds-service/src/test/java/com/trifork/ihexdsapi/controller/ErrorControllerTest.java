package com.trifork.ihexdsapi.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class ErrorControllerTest {
    @Test
    void logsRecordExceptionTypesOnly() {
        var chain = new IllegalStateException("private-marker", new IOException("private-marker"));
        assertEquals(
                "java.lang.IllegalStateException <- java.io.IOException",
                ErrorController.causeTypes(chain));
    }
}
