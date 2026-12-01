package com.laosuye.verflow.modules.release.dto;

/**
 * 发布包快照,保存申请时写入发布申请,后续执行只读取该快照。
 *
 * @param packageName 发布包文件名
 * @param packagePath 相对受控制品根目录的存储路径
 * @param packageSize 发布包字节大小
 * @param packageSha256 发布包 SHA-256 校验值
 * @author laosuye
 */
public record ReleasePackageSnapshot(String packageName, String packagePath, Long packageSize, String packageSha256) {
}