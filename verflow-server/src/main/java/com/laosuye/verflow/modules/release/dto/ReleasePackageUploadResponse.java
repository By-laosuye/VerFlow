package com.laosuye.verflow.modules.release.dto;

/**
 * 上传发布包响应,仅返回服务端生成的受控标识与校验信息,不返回磁盘绝对路径。
 *
 * @param uploadToken 受控上传令牌,保存申请时回传给服务端
 * @param packageName 上传时的原始文件名,仅供页面展示
 * @param packageSize 发布包字节大小
 * @param packageSha256 发布包 SHA-256 校验值
 * @param packageSourceType 发布包来源编码
 * @author laosuye
 */
public record ReleasePackageUploadResponse(String uploadToken, String packageName, Long packageSize,
        String packageSha256, String packageSourceType) {
}