package com.scout.backend.presentation.profile;
import com.scout.backend.domain.profile.*;
import com.scout.backend.domain.account.*;
import com.scout.backend.presentation.media.JpegPhotos;
import com.scout.backend.presentation.registry.PresentationRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public final class ProfileController {
    private final ProfileRepository repository;
    private final VerifiedAccountService accounts;
    private final ProfileComposer composer=new ProfileComposer();
    private final ProfileContract contract=new ProfileContract();
    public ProfileController(ProfileRepository repository,VerifiedAccountService accounts)throws IOException{this.repository=repository;this.accounts=accounts;}
    private UUID actor(Jwt jwt,HttpServletRequest request) {
        if(!"profile-builder-v1".equals(request.getHeader("X-Scout-Capabilities"))||!PresentationRegistry.VERSION.equals(request.getHeader("X-Scout-Components")))throw new ProfileFailure("unsupported_capability");
        return accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()),jwt.getTokenValue());
    }
    @GetMapping("/v1/profile") ResponseEntity<String> read(@AuthenticationPrincipal Jwt jwt,HttpServletRequest request){return state(repository.read(actor(jwt,request)));}
    @PostMapping(value="/v1/profile/actions",consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> submit(@AuthenticationPrincipal Jwt jwt,HttpServletRequest request) {
        UUID actor=actor(jwt,request);
        com.fasterxml.jackson.databind.JsonNode command;
        try {command=contract.command(new String(request.getInputStream().readNBytes(32769),StandardCharsets.UTF_8));}
        catch(IOException|IllegalArgumentException invalid){throw new ProfileFailure("invalid_input");}
        boolean publishWeek = "publish".equals(command.path("operation").asText())
            && Collections.list(request.getHeaders("X-Scout-Availability")).equals(List.of("week-v2"));
        return state(repository.submit(actor,command,publishWeek));
    }
    @PostMapping(value="/v1/profile/radius",consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> radius(@AuthenticationPrincipal Jwt jwt,HttpServletRequest request) {
        UUID actor=actor(jwt,request);
        try {
            var bytes=request.getInputStream().readNBytes(1025);
            return state(repository.submit(actor,contract.radius(bytes)));
        } catch(IOException|IllegalArgumentException invalid) { throw new ProfileFailure("invalid_input"); }
    }
    @PutMapping(value="/v1/profile/photos",consumes=MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<String> upload(@AuthenticationPrincipal Jwt jwt,HttpServletRequest request,
            @RequestHeader(value="If-Match",required=false)String revision,@RequestHeader(value="Idempotency-Key",required=false)String key,
            @RequestParam(required=false)String replacePhotoId) {
        UUID actor=actor(jwt,request),id,replacement;long expected;
        try {
            id=UUID.fromString(key);replacement=replacePhotoId==null?null:UUID.fromString(replacePhotoId);
            if(revision==null||!revision.matches("[0-9]+|\"[0-9]+\""))throw new IllegalArgumentException();
            expected=Long.parseLong(revision.replace("\"",""));if(expected<0||expected>9007199254740991L)throw new IllegalArgumentException();
        }catch(IllegalArgumentException|NullPointerException invalid){throw new ProfileFailure("invalid_input");}
        byte[] jpeg;try{jpeg=JpegPhotos.normalize(request.getInputStream().readNBytes(2097153));}catch(IOException invalid){throw new ProfileFailure("invalid_input");}
        return state(repository.upload(actor,id,expected,replacement,jpeg));
    }
    @GetMapping("/v1/profile/photos/{photoId}") ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt,HttpServletRequest request,@PathVariable String photoId) {
        UUID actor=actor(jwt,request),id;try{id=UUID.fromString(photoId);}catch(IllegalArgumentException invalid){throw new ProfileFailure("photo_not_found");}
        return ResponseEntity.ok().header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff").contentType(MediaType.IMAGE_JPEG).body(repository.photo(actor,id));
    }
    private ResponseEntity<String> state(ProfileRepository.State state) {
        String request=UUID.randomUUID().toString();
        return json(200,Map.of("version",1,"requestId",request,"result",Map.of("userId",state.userId(),"revision",state.revision(),"onboardingCompleted",state.onboardingCompleted(),"published",state.published(),"canSwipe",state.canSwipe(),"nextSection",state.nextSection(),"draft",ProfileValues.wire(state.draft()),"screens",composer.screens(state.draft(),request),"messages",composer.messages())));
    }
    private ResponseEntity<String> json(int status,Object value){return ResponseEntity.status(status).header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body(contract.response(value));}
    @ExceptionHandler(ProfileFailure.class) ResponseEntity<String> failure(ProfileFailure failure) {
        int status=switch(failure.code()){case "storage_unavailable","provider_unavailable"->503;case "unsupported_capability"->426;case "forbidden"->403;case "onboarding_required"->409;case "profile_required"->422;case "unauthenticated"->401;case "revision_conflict","idempotency_conflict"->409;case "photo_not_found"->404;default->422;};
        String message=switch(failure.code()){case "storage_unavailable","provider_unavailable"->"Your profile is temporarily unavailable. Try again.";case "revision_conflict"->composer.messages().conflict();case "idempotency_conflict"->"This saved request changed. Reload your profile before retrying.";case "photo_not_found"->"This photo is no longer available.";case "photo_limit"->composer.messages().photoLimit();case "profile_required"->composer.messages().profileRequired();case "onboarding_required"->"Complete your starter setup first.";case "unsupported_capability"->"Update Scout to edit your profile.";case "unauthenticated","forbidden"->"Sign in with a confirmed account to continue.";default->composer.messages().invalidInput();};
        return json(status,Map.of("version",1,"requestId",UUID.randomUUID().toString(),"error",Map.of("code",failure.code(),"message",message,"retryable",status==503,"fieldErrors",failure.fields())));
    }
    @ExceptionHandler(AccountAccessException.class) ResponseEntity<String> accountFailure(AccountAccessException failure){return failure(new ProfileFailure(failure.reason().name().toLowerCase(Locale.ROOT)));}
}
