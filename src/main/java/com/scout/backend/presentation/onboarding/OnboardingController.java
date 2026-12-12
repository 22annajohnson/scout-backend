package com.scout.backend.presentation.onboarding;

import com.scout.backend.domain.onboarding.*;
import com.scout.backend.domain.account.*;
import java.util.*;
import java.io.*;
import javax.imageio.ImageIO;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

@RestController
public final class OnboardingController {
    private final VerifiedAccountService accounts;
    private final OnboardingRepository repository;
    private final OnboardingContract contract;
    public OnboardingController(VerifiedAccountService accounts,OnboardingRepository repository) throws IOException {
        this.accounts=accounts;this.repository=repository;contract=new OnboardingContract();
    }
    @GetMapping("/v1/onboarding")
    ResponseEntity<String> get(@AuthenticationPrincipal Jwt jwt,@RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@RequestHeader(value="X-Scout-Components",required=false)String components) {
        var actor=actor(jwt,capability);return state(repository.read(actor),capability,components!=null);
    }
    @PostMapping(value="/v1/onboarding/actions",consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> submit(@AuthenticationPrincipal Jwt jwt,@RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@RequestHeader(value="X-Scout-Components",required=false)String components,@RequestBody String body) {
        var actor=actor(jwt,capability);return state(repository.submit(actor,contract.command(body)),capability,components!=null);
    }
    @PutMapping(value="/v1/onboarding/photo",consumes=MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<String> upload(@AuthenticationPrincipal Jwt jwt,@RequestHeader(value="X-Scout-Capabilities",required=false)String capability,
            @RequestHeader(value="Idempotency-Key",required=false)String key,@RequestHeader(value="If-Match",required=false)String expected,HttpServletRequest request) {
        var actor=actor(jwt,capability);
        UUID id;long revision;
        try { id=UUID.fromString(key);revision=Long.parseLong(expected);if(revision<0 || revision>9007199254740991L)throw new IllegalArgumentException(); }
        catch(RuntimeException invalid){throw new OnboardingFailure("invalid_input");}
        byte[] jpeg;
        try { jpeg=normalize(request.getInputStream().readNBytes(2097153)); }
        catch(IOException invalid){throw new OnboardingFailure("invalid_input",Map.of("photo","Choose a JPEG photo up to 2 MB."));}
        var photo=repository.upload(actor,id,revision,jpeg);
        return json(Map.of("version",1,"requestId",UUID.randomUUID().toString(),"result",Map.of("userId",actor,"photoId",photo.id(),"revision",photo.revision())));
    }
    @GetMapping("/v1/onboarding/photo/{id}")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt,@RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@PathVariable String id) {
        var actor=actor(jwt,capability);UUID photoId;
        try{photoId=UUID.fromString(id);}catch(RuntimeException invalid){throw new OnboardingFailure("photo_not_found");}
        return ResponseEntity.ok().header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff").contentType(MediaType.IMAGE_JPEG).body(repository.photo(actor,photoId).jpeg());
    }
    private UUID actor(Jwt jwt,String capability) {
        if(!"onboarding-v1".equals(capability) && !"onboarding-v2".equals(capability))throw new OnboardingFailure("unsupported_capability");
        return accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()),jwt.getTokenValue());
    }
    private ResponseEntity<String> state(OnboardingState state,String capability,boolean shared){
        String requestId=UUID.randomUUID().toString();
        return ResponseEntity.ok().header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON)
            .body(contract.response(contract.state(state,requestId,capability),capability,shared));
    }
    private ResponseEntity<String> json(Object body){return ResponseEntity.ok().header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body(contract.response(body));}
    static byte[] normalize(byte[] input) throws IOException {
        if(input.length<3 || input.length>2097152 || input[0]!=(byte)0xff || input[1]!=(byte)0xd8)throw new IOException("Invalid JPEG");
        try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
            var readers=ImageIO.getImageReaders(stream);if(!readers.hasNext())throw new IOException("Invalid JPEG");
            var reader=readers.next();
            try {
                reader.setInput(stream);int w=reader.getWidth(0),h=reader.getHeight(0);
                if(!reader.getFormatName().equalsIgnoreCase("JPEG") || w<1 || h<1 || w>2048 || h>2048 || (long)w*h>4194304)throw new IOException("Invalid dimensions");
                var image=reader.read(0);var output=new ByteArrayOutputStream();
                if(!ImageIO.write(image,"jpeg",output) || output.size()>2097152)throw new IOException("Invalid JPEG");
                return output.toByteArray();
            } finally {reader.dispose();}
        }
    }
    @ExceptionHandler(OnboardingFailure.class)
    ResponseEntity<String> failure(OnboardingFailure failure) {
        int status=switch(failure.code()) {
            case "storage_unavailable" -> 503;
            case "unsupported_capability" -> 426;
            case "photo_not_found" -> 404;
            case "revision_conflict","idempotency_conflict","photo_superseded","already_completed" -> 409;
            default -> 422;
        };
        String message=switch(failure.code()) {
            case "storage_unavailable" -> "Your setup could not be saved. Please try again.";
            case "revision_conflict","photo_superseded" -> "Your setup changed. Refresh it before continuing.";
            case "idempotency_conflict" -> "This request changed. Refresh your setup before trying again.";
            case "already_completed" -> "Your starter profile is already saved.";
            case "unsupported_capability" -> "Update Scout to continue setup.";
            case "photo_not_found" -> "This photo is unavailable. Please choose it again.";
            default -> "Check your information before continuing.";
        };
        return error(status,failure.code(),message,status==503,failure.fields());
    }
    @ExceptionHandler(AccountAccessException.class)
    ResponseEntity<String> accountFailure(AccountAccessException failure) {
        int status=switch(failure.reason()){case UNAUTHENTICATED -> 401;case FORBIDDEN -> 403;case PROVIDER_UNAVAILABLE -> 503;};
        return error(status,failure.reason().name().toLowerCase(Locale.ROOT),status==503?"Account verification is temporarily unavailable.":"Sign in with a confirmed account to continue.",status==503,Map.of());
    }
    private ResponseEntity<String> error(int status,String code,String message,boolean retryable,Map<String,String> fields) {
        return ResponseEntity.status(status).header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body(contract.response(Map.of("version",1,"requestId",UUID.randomUUID().toString(),"error",Map.of("code",code,"message",message,"retryable",retryable,"fieldErrors",fields))));
    }
}
