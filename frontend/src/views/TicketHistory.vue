<script setup lang="ts">
import { type Detail, statusLabel, formatTime } from "@/api/service/workflow";
defineProps<{detail:Detail}>();
</script>
<template>
  <div class="progress-detail">
    <p><strong>{{detail.ticket.ticketId}}</strong> · {{statusLabel[detail.ticket.status]}}</p>
    <a-timeline>
      <a-timeline-item>创建工单 · 待审核<br><small>{{formatTime(detail.ticket.createdAt)}}</small></a-timeline-item>
      <a-timeline-item v-for="item in detail.history" :key="item.actionId">
        <strong>{{statusLabel[item.fromStatus]}} → {{statusLabel[item.toStatus]}}</strong>
        <p class="note">{{item.note}}</p>
        <small>{{item.actorName}} · {{formatTime(item.createdAt)}}</small>
      </a-timeline-item>
    </a-timeline>
    <p>此处展示售后处理记录，不代表实际退款到账或扣款。</p>
  </div>
</template>
<style scoped>.progress-detail{overflow-wrap:anywhere}.note{white-space:pre-wrap;margin:8px 0}small{color:#657080}</style>
