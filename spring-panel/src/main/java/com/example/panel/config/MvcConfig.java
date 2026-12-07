package com.example.panel.config;

import org.springframework.context.annotation.Configuration;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import org.springframework.boot.webmvc.autoconfigure.WebMvcRegistrations;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class MvcConfig implements WebMvcConfigurer, WebMvcRegistrations {

    @Override
    public RequestMappingHandlerMapping getRequestMappingHandlerMapping() {
        // Spring 7 removed optional trailing separators. Register the existing
        // aliases explicitly, preserving the original URI for signatures/audit.
        return new RequestMappingHandlerMapping() {
            @Override
            protected RequestMappingInfo getMappingForMethod(Method method, Class<?> handlerType) {
                RequestMappingInfo mapping = super.getMappingForMethod(method, handlerType);
                if (mapping == null) return null;
                var paths = new LinkedHashSet<>(mapping.getPatternValues());
                for (String path : mapping.getPatternValues()) {
                    if (!path.endsWith("/") && !path.endsWith("**") && !path.contains("{*")) paths.add(path + "/");
                }
                return mapping.mutate().paths(paths.toArray(String[]::new)).build();
            }
        };
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/login").setViewName("auth/login");
        registry.addViewController("/login/").setViewName("auth/login");
        registry.addRedirectViewController("/favicon.ico", "/iguana-icon.svg");

        registry.addViewController("/error/403").setViewName("error/403");
        registry.addViewController("/error/404").setViewName("error/404");
        registry.addViewController("/error/500").setViewName("error/500");
        registry.addViewController("/error/403/").setViewName("error/403");
        registry.addViewController("/error/404/").setViewName("error/404");
        registry.addViewController("/error/500/").setViewName("error/500");
    }
}
