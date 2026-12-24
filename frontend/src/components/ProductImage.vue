<script setup lang="ts">
import { ref, watch } from 'vue'

const props = withDefaults(
  defineProps<{
    src?: string | null
    alt?: string
  }>(),
  {
    src: '',
    alt: '',
  },
)

const failed = ref(false)

watch(
  () => props.src,
  () => {
    failed.value = false
  },
)
</script>

<template>
  <div class="fm-image">
    <img
      v-if="props.src && !failed"
      :src="props.src"
      :alt="props.alt"
      loading="lazy"
      @error="failed = true"
    />
    <div v-else class="fm-image-fallback" aria-hidden="true">
      <span class="fm-image-bolt">⚡</span>
      <span class="fm-image-text">FlashMall</span>
    </div>
  </div>
</template>

<style scoped>
.fm-image {
  width: 100%;
  height: 100%;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f5ede7;
  container-type: inline-size;
}

.fm-image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.fm-image-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  padding: 0 2px;
  background: linear-gradient(135deg, #fff3eb 0%, #ffe2d2 100%);
  color: #d4521f;
  font-weight: 700;
  font-size: clamp(8px, 15cqw, 12px);
  letter-spacing: 0.2px;
  white-space: nowrap;
  user-select: none;
}

.fm-image-bolt {
  font-size: clamp(16px, 38cqw, 22px);
  line-height: 1;
}
</style>
