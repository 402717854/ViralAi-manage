#!/usr/bin/env bash
# =============================================================================
# ViralAi 前端手动打包 + 部署（Linux 服务器执行）
#
# 设计要点
#   1. 原子发布：产物先落到 releases/<时间戳>，再用软链 current 一次性切换。
#      rsync 直接覆盖线上目录的做法的风险是切换期间的几百毫秒里，
#      用户会拿到「新 index.html + 旧 js」的错配组合，报 JS 语法错误。
#   2. 保留最近 KEEP 个版本，可一条命令回滚。
#   3. 构建失败不动线上：旧目录已改名备份，失败即还原。
#
# 目录约定（由 deploy/nginx/viralai-web.conf 的 root 决定，两者必须一致）
#   /var/www/viralai-web/current  -> releases/20261124-170500/
#
# 用法
#   sudo ./publish-frontend.sh                  # 生产构建并发布
#   sudo BUILD_SCRIPT=build:stage ./publish-frontend.sh
#   sudo ./publish-frontend.sh --rollback       # 回滚到上一个版本
#   sudo ./publish-frontend.sh --list           # 查看已有版本
# =============================================================================
set -euo pipefail

WEB_ROOT="${WEB_ROOT:-/var/www/viralai-web}"
RELEASES_DIR="$WEB_ROOT/releases"
CURRENT_LINK="$WEB_ROOT/current"
KEEP="${KEEP:-5}"
BUILD_SCRIPT="${BUILD_SCRIPT:-build:prod}"
DOMAIN="${DOMAIN:-crm.viralaiai.com}"
PROJECT_DIR="${PROJECT_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"

log()  { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
fail() { printf '[FAIL] %s\n' "$*" >&2; exit 1; }

# ---------------------------------------------------------------------------
# 安全检查：WEB_ROOT 必须落在 /var/www 下。下面的清理逻辑用 rm -rf，
# 一旦 WEB_ROOT 被环境变量误设成 / 或 /usr，后果不可逆，所以先硬断言。
# ---------------------------------------------------------------------------
case "$WEB_ROOT" in
    /var/www/*) ;;
    *) fail "WEB_ROOT 必须位于 /var/www 下，当前为「$WEB_ROOT」，已中止" ;;
esac
[ "$RELEASES_DIR" != "/" ] && [ -n "$RELEASES_DIR" ] || fail "RELEASES_DIR 非法"

list_releases() {
    [ -d "$RELEASES_DIR" ] || { log "暂无任何发布版本"; return 1; }
    ls -1dt "$RELEASES_DIR"/*/ 2>/dev/null | sed 's#/$##' | xargs -r -n1 basename
}

switch_to() {
    local target="$1"
    [ -d "$RELEASES_DIR/$target" ] || fail "目标版本不存在：$target"
    ln -sfn "$RELEASES_DIR/$target" "${CURRENT_LINK}.new"
    # mv -T 对软链做覆盖式重命名，是原子操作；ln -sfn 直接覆盖非原子
    mv -Tf "${CURRENT_LINK}.new" "$CURRENT_LINK"
    log "已切换 current -> $target"
}

reload_nginx() {
    command -v nginx >/dev/null 2>&1 || { log "未检测到 nginx，跳过 reload"; return 0; }
    nginx -t || fail "nginx 配置校验失败，已保留新版本但未 reload，请检查 conf.d"
    if command -v systemctl >/dev/null 2>&1 && systemctl is-active --quiet nginx; then
        systemctl reload nginx
    else
        nginx -s reload
    fi
    log "nginx 已 reload"
}

health_check() {
    command -v curl >/dev/null 2>&1 || return 0
    if curl -fsSk --max-time 5 "https://${DOMAIN}/healthz" >/dev/null 2>&1; then
        log "健康检查通过：https://${DOMAIN}/healthz"
    else
        log "警告：健康检查失败（域名解析或证书未就绪？）请手动确认 https://${DOMAIN}/"
    fi
}

# ----------------------------- 子命令 --------------------------------------
case "${1:-}" in
    --list)
        list_releases || true
        exit 0
        ;;
    --rollback)
        # 当前 current 之前的那个版本就是回滚目标
        prev="$(list_releases | sed -n '2p')"
        [ -n "$prev" ] || fail "没有可回滚的历史版本"
        log "回滚到 $prev"
        switch_to "$prev"
        reload_nginx
        exit 0
        ;;
    "") ;;
    *) fail "未知参数：$1（支持 --list / --rollback）" ;;
esac

# ----------------------------- 1. 构建 -------------------------------------
cd "$PROJECT_DIR"
[ -f package.json ] || fail "未找到 package.json，PROJECT_DIR 是否正确？当前：$PROJECT_DIR"
command -v bun >/dev/null 2>&1 || fail "未安装 bun，请先安装：curl -fsSL https://bun.sh/install | bash"

# 依赖未安装或锁文件比 node_modules 新时补装
if [ ! -d node_modules ] || { [ -f bun.lock ] && [ bun.lock -nt node_modules ]; }; then
    log "安装依赖（bun install --frozen-lockfile）"
    bun install --frozen-lockfile
fi

# 旧产物先改名而不是删除：构建失败可原样还原
DIST_BAK=""
if [ -d dist ]; then
    DIST_BAK="dist.bak.$(date +%s)"
    mv dist "$DIST_BAK"
fi

log "开始构建：bun run $BUILD_SCRIPT"
if ! bun run "$BUILD_SCRIPT"; then
    log "构建失败，还原上一次产物"
    if [ -n "$DIST_BAK" ] && [ -d "$DIST_BAK" ]; then
        rm -rf dist && mv "$DIST_BAK" dist
    fi
    fail "构建失败，线上版本未受影响"
fi
# set -e 下不能写 `[ -n x ] && cmd`：条件为假时整条表达式返回非零会导致脚本意外退出
if [ -n "$DIST_BAK" ]; then
    rm -rf "$DIST_BAK"
fi

# ----------------------------- 2. 产物校验 ---------------------------------
[ -f dist/index.html ] || fail "构建产物缺少 dist/index.html，中止发布"
FILE_COUNT="$(find dist -type f | wc -l | tr -d ' ')"
[ "$FILE_COUNT" -gt 50 ] || fail "产物仅 $FILE_COUNT 个文件，明显不完整，中止发布"
log "产物校验通过：$FILE_COUNT 个文件，$(du -sh dist | cut -f1)"

# ----------------------------- 3. 原子发布 ---------------------------------
TS="$(date +%Y%m%d-%H%M%S)"
mkdir -p "$RELEASES_DIR"
mv dist "$RELEASES_DIR/$TS"

# nginx worker 通常以 nginx/www-data 运行，需要目录可进入、文件可读
find "$RELEASES_DIR/$TS" -type d -exec chmod 755 {} +
find "$RELEASES_DIR/$TS" -type f -exec chmod 644 {} +

switch_to "$TS"

# ----------------------------- 4. 清理旧版本 -------------------------------
mapfile -t OLD < <(list_releases | tail -n +$((KEEP + 1)))
if [ "${#OLD[@]}" -gt 0 ]; then
    for v in "${OLD[@]}"; do
        rm -rf "${RELEASES_DIR:?}/$v"
        log "清理旧版本：$v"
    done
fi

# ----------------------------- 5. 重载 + 验证 ------------------------------
reload_nginx
health_check

log "发布完成：$TS（保留最近 $KEEP 个版本）"
log "回滚命令：sudo $0 --rollback"
