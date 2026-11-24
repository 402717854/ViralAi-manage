第一步:
cd ViralAi-Vue3 && bun run build:prod
第二步:
打包 dist目录文件
第三步:
上传  服务器目录 /var/www/viralai-web/current
第四步:
加载服务器
nginx -s reload