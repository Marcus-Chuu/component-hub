package com.company.componenthub.common.persistence;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.io.StringReader;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * description : Oracle CLOB 字符串类型处理器，统一封装字符流绑定和读取细节
 */
public class StringClobTypeHandler extends BaseTypeHandler<String> {

    /**
     * description : 通过字符流向 CLOB 参数写入非空字符串
     *
     * @param statement JDBC 语句
     * @param index 参数位置
     * @param parameter 字符串
     * @param jdbcType JDBC 类型
     */
    @Override
    public void setNonNullParameter(PreparedStatement statement, int index, String parameter, JdbcType jdbcType)
            throws SQLException {
        statement.setCharacterStream(index, new StringReader(parameter), parameter.length());
    }

    /**
     * description : 按列名读取 CLOB 字符串
     *
     * @param resultSet 结果集
     * @param columnName 列名
     * @return 字符串
     */
    @Override
    public String getNullableResult(ResultSet resultSet, String columnName) throws SQLException {
        return resultSet.getString(columnName);
    }

    /**
     * description : 按列序号读取 CLOB 字符串
     *
     * @param resultSet 结果集
     * @param columnIndex 列序号
     * @return 字符串
     */
    @Override
    public String getNullableResult(ResultSet resultSet, int columnIndex) throws SQLException {
        return resultSet.getString(columnIndex);
    }

    /**
     * description : 从存储过程结果读取 CLOB 字符串
     *
     * @param statement 存储过程语句
     * @param columnIndex 列序号
     * @return 字符串
     */
    @Override
    public String getNullableResult(CallableStatement statement, int columnIndex) throws SQLException {
        return statement.getString(columnIndex);
    }
}
