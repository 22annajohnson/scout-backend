package com.scout.backend.domain.profile;
import java.util.Map;
public final class ProfileFailure extends RuntimeException {
    private final String code;
    private final Map<String,String> fields;
    public ProfileFailure(String code){this(code,Map.of());}
    public ProfileFailure(String code,Map<String,String> fields){super(code);this.code=code;this.fields=Map.copyOf(fields);}
    public String code(){return code;}
    public Map<String,String> fields(){return fields;}
}
