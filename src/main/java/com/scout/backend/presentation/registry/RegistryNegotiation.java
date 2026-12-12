package com.scout.backend.presentation.registry;

import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class RegistryNegotiation implements WebMvcConfigurer {
    public static final String HEADER="X-Scout-Components";
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler)throws Exception {
                try {
                    if(PresentationRegistry.negotiated(request.getHeader(HEADER),request.getHeader("X-Scout-Capabilities")))
                        response.setHeader(HEADER,PresentationRegistry.VERSION);
                    return true;
                }catch(IllegalArgumentException unsupported) {
                    response.setStatus(426);response.setContentType("application/json");response.setHeader("Cache-Control","no-store");
                    String fields=(request.getRequestURI().startsWith("/v1/onboarding")||request.getRequestURI().startsWith("/v1/profile"))?",\"fieldErrors\":{}":"";
                    response.getWriter().write("{\"version\":1,\"requestId\":\"registry-negotiation\",\"error\":{\"code\":\"unsupported_capability\",\"message\":\"Update Scout to display these components.\",\"retryable\":false"+fields+"}}");
                    return false;
                }
            }
        }).addPathPatterns("/v1/**");
    }
}
