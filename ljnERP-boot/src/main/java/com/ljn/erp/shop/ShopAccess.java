package com.ljn.erp.shop;

import com.ljn.erp.controller.PlatformConfigController;
import com.ljn.erp.controller.UserController;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Arrays;

/** 门店版只开放登录、验证码和门店业务，避免旧接口越过成本及库存校验。 */
@Configuration
public class ShopAccess implements WebMvcConfigurer, HandlerInterceptor {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) return true;
        HandlerMethod endpoint = (HandlerMethod)handler;
        Class<?> type = endpoint.getBeanType();
        if (ShopController.class.isAssignableFrom(type)) return true;
        if (UserController.class.isAssignableFrom(type) &&
                Arrays.asList("login","logout","randomImage","updatePwd").contains(endpoint.getMethod().getName())) return true;
        if (PlatformConfigController.class.isAssignableFrom(type) &&
                "/platformConfig/getPlatform/checkcodeFlag".equals(request.getServletPath())) return true;
        if (!type.getName().startsWith("com.ljn.erp.")) return true;
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        return false;
    }
}
