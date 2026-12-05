#!/usr/bin/env bash
#
# 首次把代码推到 GitHub。
# 用法：把下面的 USERNAME 改成你的 GitHub 用户名，然后
#   chmod +x push.sh && ./push.sh
#
set -e

USERNAME="your-name"          # ← 改这里
REPO="SmartIsland"            # 仓库名，和 GitHub 上新建的一致

if [ "$USERNAME" = "your-name" ]; then
  echo "请先把脚本里的 USERNAME 改成你的 GitHub 用户名。"
  exit 1
fi

if [ ! -d .git ]; then
  git init -b main
fi

git add .
git commit -m "feat: SmartIsland 1.8.0 — Android 灵动岛式状态胶囊" || true

if git remote get-url origin >/dev/null 2>&1; then
  git remote set-url origin "https://github.com/$USERNAME/$REPO.git"
else
  git remote add origin "https://github.com/$USERNAME/$REPO.git"
fi

git branch -M main
git push -u origin main

echo
echo "完成：https://github.com/$USERNAME/$REPO"
echo "下一步：Releases → Draft a new release → tag v1.8.0 → 上传 APK"
