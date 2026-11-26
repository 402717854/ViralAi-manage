  ### 第一步:
     # 构建模式：  生产环境用 build:prod（VITE_APP_BASE_API=/prod-api）
     # 测试环境用 build:stage（VITE_APP_BASE_API=/stage-api）
     cd ViralAi-Vue3 && bun run build:prod
  ### 第二步:
     打包 dist目录文件
  ### 第三步:
    上传  服务器目录 /var/www/viralai-web/current
  ### 第四步:
    加载服务器
    nginx -s reload