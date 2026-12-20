package com.lumen.procurement.security;

import com.lumen.common.security.JwtUtil;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 4.48 注册 SupplierContextFilter 为具名 bean，禁止全局 servlet 自动注册 (仿 CustomerSecurityConfig). */
@Configuration
public class SupplierSecurityConfig {

    @Bean
    public SupplierContextFilter supplierContextFilter(JwtUtil jwtUtil) {
        return new SupplierContextFilter(jwtUtil);
    }

    @Bean
    public FilterRegistrationBean<SupplierContextFilter> supplierContextFilterRegistration(
            SupplierContextFilter supplierContextFilter) {
        FilterRegistrationBean<SupplierContextFilter> reg = new FilterRegistrationBean<>(supplierContextFilter);
        reg.setEnabled(false);
        return reg;
    }
}
