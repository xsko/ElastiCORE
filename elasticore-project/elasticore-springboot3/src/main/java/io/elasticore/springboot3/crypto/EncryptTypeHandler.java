package io.elasticore.springboot3.crypto;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

/**
 * A MyBatis column kept encrypted, as {@link EncryptConverter} keeps a JPA one: written {@code v1:...} or by a
 * TextEncryptor bean of the application, read as the value. The generated mappers name it on every {@code @encrypt}
 * column; on one with a policy, the subclass the generator writes.
 */
public class EncryptTypeHandler extends BaseTypeHandler<String> {

    public EncryptTypeHandler() {
        FieldCrypto.markUsed(policy());
    }

    /**
     * The name of the TextEncryptor bean that keeps the column - a constant, asked while the handler is made; "" for
     * the application's one, or the built-in cipher.
     */
    protected String policy() {
        return "";
    }

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setString(i, ColumnCipher.encrypt(policy(), parameter));
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return ColumnCipher.decrypt(policy(), rs.getString(columnName));
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return ColumnCipher.decrypt(policy(), rs.getString(columnIndex));
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return ColumnCipher.decrypt(policy(), cs.getString(columnIndex));
    }
}
