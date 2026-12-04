package com.groupvm.testing;

import com.groupvm.catalog.resource.ApiExceptionHandler;
import com.groupvm.catalog.resource.CatalogSecurity;
import com.groupvm.catalog.resource.ProductResource;
import com.groupvm.catalog.resource.RequestCorrelationFilter;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.Import;

@SpringBootConfiguration
@EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class, FlywayAutoConfiguration.class})
@Import({ProductResource.class, ApiExceptionHandler.class, CatalogSecurity.class,
        RequestCorrelationFilter.class})
public class CatalogHttpTestApplication {}
