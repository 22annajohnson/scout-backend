package com.scout.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ContractSchemaSourceTests {
    @Test void allAuthoredAndGeneratedSchemasConformToOfflineDraft202012MetaSchema() throws Exception {
        // Resolve the specification from our pinned validator JAR, never the network.
        var factory=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
            builder->builder.schemaMappers(mappers->mappers.mapPrefix("https://json-schema.org/","classpath:")));
        var meta=factory.getSchema(SchemaLocation.of("https://json-schema.org/draft/2020-12/schema"));
        var mapper=new ObjectMapper();
        // Prove this is meta-validation, not merely parsing well-formed JSON.
        assertThat(meta.validate(mapper.readTree("{\"type\":\"not-a-type\"}"))).isNotEmpty();
        try(var files=Files.walk(Path.of("contracts"))) {
            for(var file:files.filter(p->p.toString().endsWith(".schema.json")).toList())
                assertThat(meta.validate(mapper.readTree(Files.readString(file)))).as(file.toString()).isEmpty();
        }
    }
}
