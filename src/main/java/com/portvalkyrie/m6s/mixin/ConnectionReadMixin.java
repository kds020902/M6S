package com.portvalkyrie.m6s.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 첫 접속이 가끔 "로그인 중"에서 멈추던 것.
 * 패킷을 보내는 스레드의 읽기 끄기와 네트워크 스레드의 읽기 켜기가 엇갈리면, 켜져 있다고 표시만 되고 실제로는
 * 아무것도 읽지 않음. 단계가 바뀔 때마다 읽기를 한 번 더 걸어 줌 (이미 읽는 중이면 아무 일도 없음)
 */
@Mixin(value = Connection.class, remap = false)
public abstract class ConnectionReadMixin {
    @Inject(method = "m_129498_(Lnet/minecraft/network/ConnectionProtocol;)V", at = @At("TAIL"), require = 0)
    private void m6s$readAgain(ConnectionProtocol protocol, CallbackInfo ci) {
        Channel c = ((Connection) (Object) this).channel();
        c.eventLoop().execute(() -> {
            if (c.config().isAutoRead()) {
                c.read();
            }
        });
    }
}
