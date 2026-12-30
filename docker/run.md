
#  Docker Compose 安装中间件 MySQL、Redis、Minio

## 安装

```bash
docker-compose -f ./docker-compose.yml -p sk-flowboot up -d
```

- `-p sk-flowboot` 指定命名空间，避免与其他容器冲突，这里方便管理，统一管理和卸载

## 卸载
```bash
docker-compose -f ./docker-compose.yml -p sk-flowboot down
```

