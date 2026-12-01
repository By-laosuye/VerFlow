package com.laosuye.verflow.modules.host.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.host.dto.HostRequest;
import com.laosuye.verflow.modules.host.dto.HostResponse;
import com.laosuye.verflow.modules.host.entity.Host;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import jakarta.annotation.Resource;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 目标主机管理服务，负责主机字段校验、敏感登录内容加密和分组归属校验。
 *
 * @author laosuye
 */
@Service
public class HostService {

    private static final Logger LOGGER = LoggerFactory.getLogger(HostService.class);
    private static final Pattern HOST_ADDRESS_PATTERN = Pattern.compile(
            "^(?=.{1,253}$)[A-Za-z0-9](?:[A-Za-z0-9.:-]*[A-Za-z0-9])?$");
    private static final Pattern LOGIN_USER_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final Pattern TEMP_DIRECTORY_PATTERN = Pattern.compile("^/(?!.*(?:\\.\\.|[\\r\\n\\u0000;|&`$])).+$");

    /** 主机数据访问对象。 */
    @Resource
    private HostMapper hostMapper;

    /** 主机分组服务。 */
    @Autowired
    private HostGroupService hostGroupService;

    /** 主机敏感内容加密服务。 */
    @Autowired
    private HostSecretCryptoService hostSecretCryptoService;

    /** 按所属分组分页查询主机，不返回敏感登录内容。 */
    public PageResponse<HostResponse> pageByGroup(Long hostGroupId, long pageNo, long pageSize) {
        hostGroupService.getRequiredGroup(hostGroupId);
        Page<Host> page = new Page<>(pageNo, pageSize);
        IPage<Host> result = hostMapper.selectPage(page, Wrappers.<Host>lambdaQuery()
                .eq(Host::getHostGroupId, hostGroupId)
                .orderByAsc(Host::getHostName));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(),
                result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 新增主机并加密保存密码或私钥。 */
    @Transactional(rollbackFor = Exception.class)
    public HostResponse create(HostRequest request) {
        validateRequest(request);
        requireLoginSecret(request.loginSecret());
        ensureHostNameAvailable(request.hostName().trim(), null);
        Host host = new Host();
        applyRequest(host, request, true);
        hostMapper.insert(host);
        LOGGER.info("新增主机 hostId={} hostName={} hostGroupId={}",
                host.getId(), host.getHostName(), host.getHostGroupId());
        return toResponse(host);
    }

    /** 修改主机；敏感字段为空时保留原值。 */
    @Transactional(rollbackFor = Exception.class)
    public HostResponse update(Long id, HostRequest request) {
        Host host = getRequiredHost(id);
        validateRequest(request);
        ensureHostNameAvailable(request.hostName().trim(), id);
        boolean loginTypeChanged = !host.getLoginType().equals(request.loginType().trim());
        if (loginTypeChanged) {
            requireLoginSecret(request.loginSecret());
        }
        applyRequest(host, request, false);
        hostMapper.updateById(host);
        LOGGER.info("修改主机 hostId={} hostName={} hostGroupId={}",
                host.getId(), host.getHostName(), host.getHostGroupId());
        return toResponse(host);
    }

    /** 逻辑删除主机。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Host host = getRequiredHost(id);
        hostMapper.deleteById(id);
        LOGGER.info("删除主机 hostId={} hostName={} hostGroupId={}",
                host.getId(), host.getHostName(), host.getHostGroupId());
    }

    /** 获取存在且启用的主机，供 SSH 连通性测试使用。 */
    public Host getRequiredEnabledHost(Long id) {
        Host host = getRequiredHost(id);
        if (!Integer.valueOf(1).equals(host.getStatus())) {
            throw new IllegalArgumentException("已禁用主机不能进行连接测试");
        }
        return host;
    }

    /**
     * 校验尚未保存的主机表单，供连接测试使用；不会写入数据库。
     *
     * @param request 当前主机表单内容
     */
    public void validateForConnectionTest(HostRequest request) {
        validateRequest(request);
        requireLoginSecret(request.loginSecret());
        hostGroupService.getRequiredGroup(request.hostGroupId());
    }

    /** 获取存在且未逻辑删除的主机。 */
    private Host getRequiredHost(Long id) {
        Host host = hostMapper.selectById(id);
        if (host == null) {
            throw new IllegalArgumentException("主机不存在或已删除");
        }
        return host;
    }

    /** 将请求字段写入实体，并按规则加密新的敏感登录内容。 */
    private void applyRequest(Host host, HostRequest request, boolean creating) {
        hostGroupService.getRequiredGroup(request.hostGroupId());
        host.setHostName(request.hostName().trim());
        host.setHostGroupId(request.hostGroupId());
        host.setHostAddress(request.hostAddress().trim());
        host.setSshPort(request.sshPort());
        host.setLoginUser(request.loginUser().trim());
        host.setLoginType(request.loginType().trim());
        host.setTempDirectory(request.tempDirectory().trim());
        host.setRemark(normalizeOptionalText(request.remark()));
        host.setStatus(request.status());
        if (creating || (request.loginSecret() != null && !request.loginSecret().isBlank())) {
            HostSecretCryptoService.EncryptedSecret encryptedSecret = hostSecretCryptoService.encrypt(request.loginSecret());
            host.setEncryptedLoginSecret(encryptedSecret.cipherText());
            host.setLoginSecretIv(encryptedSecret.iv());
        }
    }

    /** 校验地址、用户名、登录方式和临时目录均满足受控输入要求。 */
    private void validateRequest(HostRequest request) {
        if (!HOST_ADDRESS_PATTERN.matcher(request.hostAddress().trim()).matches()) {
            throw new IllegalArgumentException("主机IP或主机名格式非法");
        }
        if (!LOGIN_USER_PATTERN.matcher(request.loginUser().trim()).matches()) {
            throw new IllegalArgumentException("SSH用户仅允许字母、数字、点、下划线和连字符");
        }
        if (!"PASSWORD".equals(request.loginType().trim()) && !"PRIVATE_KEY".equals(request.loginType().trim())) {
            throw new IllegalArgumentException("登录方式仅支持密码登录或私钥登录");
        }
        if (!TEMP_DIRECTORY_PATTERN.matcher(request.tempDirectory().trim()).matches()) {
            throw new IllegalArgumentException("临时目录必须是安全的绝对路径");
        }
    }

    /** 确保创建或切换登录方式时已提交敏感登录内容。 */
    private void requireLoginSecret(String loginSecret) {
        if (loginSecret == null || loginSecret.isBlank()) {
            throw new IllegalArgumentException("密码或私钥不能为空");
        }
    }

    /** 确保逻辑未删除范围内的主机名称不重复。 */
    private void ensureHostNameAvailable(String hostName, Long excludedId) {
        Long count = hostMapper.selectCount(Wrappers.<Host>lambdaQuery()
                .eq(Host::getHostName, hostName)
                .ne(excludedId != null, Host::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("主机名称已存在");
        }
    }

    /** 转换为不含敏感内容的响应对象。 */
    private HostResponse toResponse(Host host) {
        return new HostResponse(
                host.getId(), host.getHostName(), host.getHostGroupId(), host.getHostAddress(), host.getSshPort(),
                host.getLoginUser(), host.getLoginType(),
                host.getEncryptedLoginSecret() != null && !host.getEncryptedLoginSecret().isBlank(),
                host.getTempDirectory(), host.getRemark(), host.getStatus());
    }

    /** 规范可为空的备注字段。 */
    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
