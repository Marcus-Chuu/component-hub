-- =====================================================================
-- Component Hub 测试数据清理（仅限本地/测试库）
-- 用途：把组件、AI 解析任务、文件、日志等运行期数据清空，保留账号、角色、部门、
--       业务系统、组件分类、系统仓库配置与自动扫描开关表结构。
-- 与 reset-test-business-data.sql 的区别：本脚本不做备份表，直接删除，步骤更轻量；
--       需要可恢复的清理请用 reset / restore 那对脚本。
--
-- 使用：
--   sqlplus COMPONENT_HUB/密码@//host:port/service @clear-test-data.sql
--   脚本不自动提交，方便回滚。确认输出无误后执行 COMMIT;，需要放弃则执行 ROLLBACK;
--
-- 执行前请暂停人工操作，并先关闭「系统配置 → 自动扫描」的定时扫描（本脚本会把它重置为停用）。
--
-- 磁盘缓存（按需另外清理，与数据库无关）：
--   上传文件：清空 component-hub.storage.upload-dir 目录内容
--             （local 默认 D:/Codex/ComponentHub/test-data/runtime/uploads，prod 为 /var/lib/component-hub/uploads）
--   仓库克隆缓存：可保留复用；要彻底重来再删 component-hub.storage.repository-cache-dir
-- =====================================================================

WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
SET SERVEROUTPUT ON
SET DEFINE OFF

DECLARE
    -- 删除顺序：先子表后主表，避免外键冲突
    v_tables SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
        'COMPONENT_IMAGE', 'COMPONENT_TAG_REL', 'COMPONENT_VIEW_DAILY',
        'COMPONENT_PREVIEW', 'COMPONENT_DEPENDENCY', 'COMPONENT_CSS_VAR',
        'COMPONENT_METHOD', 'COMPONENT_SLOT', 'COMPONENT_EXAMPLE',
        'COMPONENT_EVENT', 'COMPONENT_PROP', 'COMPONENT', 'COMPONENT_TAG',
        'AI_PARSE_RESULT', 'AI_PARSE_SOURCE', 'AI_PARSE_TASK',
        'FILE_OBJECT', 'AUTO_DRAFT_LOG');
    v_count NUMBER;
    v_total NUMBER := 0;
BEGIN
    IF USER <> 'COMPONENT_HUB' THEN
        RAISE_APPLICATION_ERROR(-20001, 'Only the COMPONENT_HUB test schema is allowed');
    END IF;

    -- 有排队或运行中的 AI 任务时先停下，否则清理会与任务写入冲突
    SELECT COUNT(*) INTO v_count FROM AI_PARSE_TASK WHERE STATUS IN ('PENDING', 'RUNNING');
    IF v_count > 0 THEN
        RAISE_APPLICATION_ERROR(-20003, 'Active AI tasks exist. Finish or cancel them before cleanup');
    END IF;

    DBMS_OUTPUT.PUT_LINE('---- 清理前 ----');
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM ' || v_tables(i) INTO v_count;
        DBMS_OUTPUT.PUT_LINE(RPAD(v_tables(i), 26) || v_count);
    END LOOP;
    SELECT COUNT(*) INTO v_count FROM AUDIT_LOG WHERE TARGET_TYPE IN ('COMPONENT', 'AI_PARSE_TASK', 'FILE_OBJECT');
    DBMS_OUTPUT.PUT_LINE(RPAD('AUDIT_LOG(组件/任务/文件)', 26) || v_count);
    SELECT COUNT(*) INTO v_count FROM AUTO_DRAFT_SETTING WHERE ENABLED = 1;
    DBMS_OUTPUT.PUT_LINE(RPAD('AUTO_DRAFT_SETTING(启用)', 26) || v_count);

    DBMS_OUTPUT.PUT_LINE('---- 开始清理 ----');
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'DELETE FROM ' || v_tables(i);
        v_total := v_total + SQL%ROWCOUNT;
        DBMS_OUTPUT.PUT_LINE('DELETE ' || RPAD(v_tables(i), 26) || SQL%ROWCOUNT);
    END LOOP;

    -- 审计日志只清与业务对象相关的记录，登录等账号审计保留
    DELETE FROM AUDIT_LOG WHERE TARGET_TYPE IN ('COMPONENT', 'AI_PARSE_TASK', 'FILE_OBJECT');
    v_total := v_total + SQL%ROWCOUNT;
    DBMS_OUTPUT.PUT_LINE('DELETE ' || RPAD('AUDIT_LOG', 26) || SQL%ROWCOUNT);

    -- 定时扫描开关回到停用，避免清理后又被自动扫描写入数据
    UPDATE AUTO_DRAFT_SETTING SET ENABLED = 0, UPDATED_AT = SYSTIMESTAMP WHERE ENABLED = 1;
    DBMS_OUTPUT.PUT_LINE('UPDATE ' || RPAD('AUTO_DRAFT_SETTING', 26) || SQL%ROWCOUNT || ' (置为停用)');

    DBMS_OUTPUT.PUT_LINE('---- 清理后 ----');
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM ' || v_tables(i) INTO v_count;
        DBMS_OUTPUT.PUT_LINE(RPAD(v_tables(i), 26) || v_count);
    END LOOP;

    DBMS_OUTPUT.PUT_LINE('合计删除 ' || v_total || ' 行；账号、角色、部门、系统、分类、仓库配置均已保留。');
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/

PROMPT
PROMPT 尚未提交：确认上面输出无误后执行  COMMIT;   需要放弃则执行  ROLLBACK;
PROMPT 提示：组件/任务的序列值不会回退，新数据主键会接着往下发；磁盘缓存按需另行清理。
