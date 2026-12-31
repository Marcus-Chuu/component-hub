-- 清除自动扫描产生且从未发布的草稿，保留表结构和其他业务数据。
-- 建议先暂停自动扫描或停止后端，并备份数据库，以应用 schema 所有者连接。
-- 当前组件表没有独立扫描来源字段，自动扫描的固定维护人标记为“系统自动生成”。
-- 人工使用相同标记的未发布草稿也会命中；执行前可按 README 中的查询核对范围。
-- 包含已经逻辑删除的匹配草稿，物理删除后释放组件编码。
-- 不清理共享标签、文件记录或磁盘文件、AI 解析任务、扫描日志、审计及基础配置。
-- 全部 DML 成功后提交，锁冲突或删除失败时回滚并退出；允许重复执行。
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET DEFINE OFF
SET AUTOCOMMIT OFF
SET SERVEROUTPUT ON SIZE UNLIMITED

DECLARE
    c_auto_maintainer CONSTANT VARCHAR2(128) := '系统自动生成';
    c_predicate CONSTANT VARCHAR2(1000) :=
        q'[STATUS = 'DRAFT' AND PUBLISHED_AT IS NULL AND MAINTAINER_NAME = :maintainer_name]';
    v_child_tables SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
        'COMPONENT_PROP', 'COMPONENT_EVENT', 'COMPONENT_SLOT', 'COMPONENT_METHOD',
        'COMPONENT_CSS_VAR', 'COMPONENT_DEPENDENCY', 'COMPONENT_EXAMPLE',
        'COMPONENT_PREVIEW', 'COMPONENT_IMAGE', 'COMPONENT_TAG_REL', 'COMPONENT_VIEW_DAILY');
    v_expected NUMBER;
    v_deleted NUMBER;
BEGIN
    IF USER IN ('SYS', 'SYSTEM') OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> USER THEN
        RAISE_APPLICATION_ERROR(-20111, 'Connect directly as the application schema owner');
    END IF;

    -- 锁定全部关联表后再执行任何删除，不修改扫描开关或持久化系统配置。
    LOCK TABLE COMPONENT IN EXCLUSIVE MODE NOWAIT;
    FOR i IN 1 .. v_child_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'LOCK TABLE ' || v_child_tables(i) || ' IN EXCLUSIVE MODE NOWAIT';
    END LOOP;

    EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM COMPONENT WHERE ' || c_predicate
        INTO v_expected USING c_auto_maintainer;
    DBMS_OUTPUT.PUT_LINE('Matching never-published automatic drafts = ' || v_expected);

    -- 表名来自固定清单，所有子表使用同一筛选条件，先删除外键关联再删除主记录。
    FOR i IN 1 .. v_child_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'DELETE FROM ' || v_child_tables(i)
            || ' WHERE COMPONENT_ID IN (SELECT ID FROM COMPONENT WHERE ' || c_predicate || ')'
            USING c_auto_maintainer;
        DBMS_OUTPUT.PUT_LINE(v_child_tables(i) || ' deleted rows = ' || SQL%ROWCOUNT);
    END LOOP;

    EXECUTE IMMEDIATE 'DELETE FROM COMPONENT WHERE ' || c_predicate USING c_auto_maintainer;
    v_deleted := SQL%ROWCOUNT;
    IF v_deleted <> v_expected THEN
        RAISE_APPLICATION_ERROR(-20112, 'Draft deletion count changed; all deletions rolled back');
    END IF;
    COMMIT;
    DBMS_OUTPUT.PUT_LINE('PASS: removed automatic drafts = ' || v_deleted || '; other data retained.');
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/
