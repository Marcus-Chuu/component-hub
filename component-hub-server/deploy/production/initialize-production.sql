-- 正式名单：224493 / chu / 投行应用研发部 / ADMIN。
-- 部门编码 INVESTMENT_BANKING_DEV 为部署用编码，可在首次执行前统一调整。
-- 先用 GeneratePasswordHash.java 生成密码哈希，替换下面唯一的 REPLACE_WITH_BCRYPT_HASH。
-- SET DEFINE OFF 防止 SQL*Plus 将姓名或哈希中的 & 当作替换变量。
-- 可单独重复执行。重复执行会重置名单内账号密码并将其角色精确设为指定角色。
-- 无自动提交。与 reset-production-data.sql 在同一会话执行可整体回滚。
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET AUTOCOMMIT OFF
SET ECHO OFF
SET VERIFY OFF
SET DEFINE OFF
SET SERVEROUTPUT ON

DECLARE
    v_department_code CONSTANT VARCHAR2(64) := 'INVESTMENT_BANKING_DEV';
    v_department_name CONSTANT VARCHAR2(128) := '投行应用研发部';
    v_department_id NUMBER;
    v_count NUMBER;

    PROCEDURE upsert_account(
        p_employee_no VARCHAR2, p_name VARCHAR2, p_password_hash VARCHAR2, p_role_code VARCHAR2
    ) IS
        v_user_id NUMBER;
        v_role_id NUMBER;
        v_matches NUMBER;
    BEGIN
        IF TRIM(p_employee_no) IS NULL OR LENGTHB(p_employee_no) > 64
           OR TRIM(p_name) IS NULL OR LENGTHB(p_name) > 128
           OR p_role_code IS NULL OR p_role_code NOT IN ('ADMIN', 'MAINTAINER', 'USER') THEN
            RAISE_APPLICATION_ERROR(-20111, 'Invalid account or role');
        END IF;
        IF p_password_hash IS NULL
           OR NOT REGEXP_LIKE(p_password_hash, '^\$2[aby]\$10\$[./A-Za-z0-9]{53}$', 'c') THEN
            RAISE_APPLICATION_ERROR(-20112, 'Replace REPLACE_WITH_BCRYPT_HASH using GeneratePasswordHash.java');
        END IF;
        -- 登录按工号忽略大小写，避免刷出登录歧义账号。
        SELECT COUNT(*) INTO v_matches FROM SYS_USER
        WHERE UPPER(EMPLOYEE_NO) = UPPER(TRIM(p_employee_no));
        IF v_matches > 1 THEN
            RAISE_APPLICATION_ERROR(-20113, 'Ambiguous employee number: ' || p_employee_no);
        END IF;
        MERGE INTO SYS_USER u
        USING (SELECT TRIM(p_employee_no) AS EMPLOYEE_NO FROM DUAL) s
        ON (UPPER(u.EMPLOYEE_NO) = UPPER(s.EMPLOYEE_NO))
        WHEN MATCHED THEN UPDATE SET
            u.NAME = TRIM(p_name), u.PASSWORD_HASH = p_password_hash,
            u.DEPT_ID = v_department_id, u.STATUS = 'ENABLED', u.DELETED = 0,
            u.UPDATED_BY = 0, u.UPDATED_AT = SYSTIMESTAMP,
            u.VERSION_LOCK = u.VERSION_LOCK + 1
        WHEN NOT MATCHED THEN INSERT (EMPLOYEE_NO, NAME, PASSWORD_HASH, DEPT_ID, STATUS)
            VALUES (s.EMPLOYEE_NO, TRIM(p_name), p_password_hash, v_department_id, 'ENABLED');
        SELECT ID INTO v_user_id FROM SYS_USER
        WHERE UPPER(EMPLOYEE_NO) = UPPER(TRIM(p_employee_no));
        SELECT ID INTO v_role_id FROM SYS_ROLE WHERE CODE = p_role_code AND DELETED = 0;
        DELETE FROM SYS_USER_ROLE WHERE USER_ID = v_user_id;
        INSERT INTO SYS_USER_ROLE (USER_ID, ROLE_ID) VALUES (v_user_id, v_role_id);
        DBMS_OUTPUT.PUT_LINE('Account ready: ' || p_employee_no || ' role=' || p_role_code);
    END upsert_account;
BEGIN
    IF USER <> 'COMPONENT_HUB'
       OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> USER THEN
        RAISE_APPLICATION_ERROR(-20101, 'Connect directly as COMPONENT_HUB in its own schema');
    END IF;
    LOCK TABLE SYS_DEPARTMENT IN EXCLUSIVE MODE NOWAIT;
    LOCK TABLE SYS_ROLE IN EXCLUSIVE MODE NOWAIT;
    LOCK TABLE SYS_USER IN EXCLUSIVE MODE NOWAIT;
    LOCK TABLE SYS_USER_ROLE IN EXCLUSIVE MODE NOWAIT;

    MERGE INTO SYS_ROLE r
    USING (
        SELECT 'ADMIN' AS CODE, '平台管理员' AS NAME FROM DUAL
        UNION ALL SELECT 'MAINTAINER', '组件维护者' FROM DUAL
        UNION ALL SELECT 'USER', '普通用户' FROM DUAL
    ) s ON (r.CODE = s.CODE)
    WHEN MATCHED THEN UPDATE SET r.NAME = s.NAME, r.DELETED = 0,
        r.UPDATED_BY = 0, r.UPDATED_AT = SYSTIMESTAMP, r.VERSION_LOCK = r.VERSION_LOCK + 1
    WHEN NOT MATCHED THEN INSERT (CODE, NAME) VALUES (s.CODE, s.NAME);

    MERGE INTO SYS_DEPARTMENT d
    USING (SELECT v_department_code AS CODE FROM DUAL) s ON (d.CODE = s.CODE)
    WHEN MATCHED THEN UPDATE SET d.NAME = v_department_name, d.STATUS = 'ENABLED',
        d.DELETED = 0, d.UPDATED_BY = 0, d.UPDATED_AT = SYSTIMESTAMP,
        d.VERSION_LOCK = d.VERSION_LOCK + 1
    WHEN NOT MATCHED THEN INSERT (CODE, NAME, STATUS)
        VALUES (s.CODE, v_department_name, 'ENABLED');
    SELECT ID INTO v_department_id FROM SYS_DEPARTMENT WHERE CODE = v_department_code;

    -- 正式账号名单区。哈希必须保留单引号和完整 60 个字符。
    upsert_account('224493', 'chu', 'REPLACE_WITH_BCRYPT_HASH', 'ADMIN');

    SELECT COUNT(*) INTO v_count
    FROM SYS_USER u
    JOIN SYS_DEPARTMENT d ON d.ID = u.DEPT_ID AND d.DELETED = 0 AND d.STATUS = 'ENABLED'
    JOIN SYS_USER_ROLE ur ON ur.USER_ID = u.ID AND ur.DELETED = 0
    JOIN SYS_ROLE r ON r.ID = ur.ROLE_ID AND r.DELETED = 0 AND r.CODE = 'ADMIN'
    WHERE u.DELETED = 0 AND u.STATUS = 'ENABLED';
    IF v_count = 0 THEN
        RAISE_APPLICATION_ERROR(-20114, 'At least one enabled ADMIN is required');
    END IF;
    DBMS_OUTPUT.PUT_LINE('Production accounts initialized. NOT COMMITTED.');
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/
PROMPT Run verify-production.sql, then COMMIT or ROLLBACK in this session.
