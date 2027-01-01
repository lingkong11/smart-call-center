package com.smartcallcenter.store.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.smartcallcenter.security.TenantContext;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;
import java.util.Set;

/** Forces tenant_id on every business SQL and pins pagination to the PostgreSQL dialect. */
@Configuration
@MapperScan(basePackages = {"com.smartcallcenter.store.mapper", "com.smartcallcenter.integration",
        "com.smartcallcenter.metrics", "com.smartcallcenter.knowledge"},
        annotationClass = Mapper.class)
public class MybatisPlusConfig {

    private static final Set<String> IGNORED_TABLES = Set.of(
            "tenant", "tenant_user", "flyway_schema_history");

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantLineHandler() {
            @Override
            public String getTenantIdColumn() {
                return "tenant_id";
            }

            @Override
            public Expression getTenantId() {
                return new LongValue(TenantContext.get());
            }

            @Override
            public boolean ignoreTable(String tableName) {
                return IGNORED_TABLES.contains(tableName.toLowerCase(Locale.ROOT));
            }
        }));
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        return interceptor;
    }
}
