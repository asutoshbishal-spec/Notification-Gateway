package com.cmp.ngw.infrastructure.configuration;

import org.hibernate.dialect.MySQLDialect;
import org.hibernate.type.descriptor.jdbc.JdbcType;
import org.hibernate.type.descriptor.jdbc.spi.JdbcTypeRegistry;

import java.sql.Types;

/**
 * Custom MySQL dialect to fix schema validation for LONGTEXT columns.
 *
 * The default MySQLDialect maps @Lob to CLOB which maps to tinytext in MySQL.
 * However, our migrations use LONGTEXT for better capacity.
 * This override ensures LONGTEXT columns are correctly accepted as CLOB-equivalent
 * during schema validation, while preserving H2 CLOB compatibility.
 */
public class MySQLCustomDialect extends MySQLDialect {

    @Override
    public JdbcType resolveSqlTypeDescriptor(
            String columnTypeName,
            int jdbcTypeCode,
            int precision,
            int scale,
            JdbcTypeRegistry jdbcTypeRegistry) {
        // Map MySQL TEXT types to CLOB for @Lob compatibility
        String baseTypeName = columnTypeName.toLowerCase();
        if (baseTypeName.startsWith("longtext") || baseTypeName.startsWith("mediumtext") || baseTypeName.startsWith("text")) {
            return jdbcTypeRegistry.getDescriptor(Types.CLOB);
        }
        return super.resolveSqlTypeDescriptor(columnTypeName, jdbcTypeCode, precision, scale, jdbcTypeRegistry);
    }
}
