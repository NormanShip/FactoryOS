<script setup>
defineProps({ index: { type: Number, required: true } })
const palettes = [
  ['#e67c27','#b65612','#fff1dc','#ffb761'],
  ['#537bcb','#35559d','#e5edfb','#91b1ee'],
  ['#329885','#176e62','#daf1eb','#86c5b7']
]
</script>

<template>
  <svg class="building" viewBox="0 0 190 136" aria-hidden="true"
       :style="{ '--paint': palettes[index % 3][0], '--edge': palettes[index % 3][1],
         '--wash': palettes[index % 3][2], '--light': palettes[index % 3][3] }">
    <path fill="var(--wash)" opacity=".55" d="m5 84 90-45 90 45-90 45z"/>
    <path fill="#788499" opacity=".15" d="m15 86 92-46 75 37-91 46z"/>
    <g v-if="index % 3 === 1" fill="#8894a5">
      <path d="M31 53V22q4-4 9 0v31zm14-6V15q4-4 9 0v32z"/>
      <path fill="#c4ceda" d="M32 53V22l4-2v32zm14-6V15l4-2v32z"/>
      <ellipse cx="35.5" cy="22" rx="4.5" ry="2"/><ellipse cx="49.5" cy="15" rx="4.5" ry="2"/>
    </g>
    <g transform="translate(24 46)">
      <g transform="translate(64 32) skewY(-26.565)">
        <path fill="#bac7d4" d="M0 0h72v38H0z"/>
        <path fill="#a1afc0" d="M0 34h72v4H0z"/>
        <path v-for="n in 17" :key="n" :d="'M'+n*4+' 0v34'" stroke="#dbe2ea" stroke-width="1.5"/>
        <rect y="5" width="72" height="4" fill="var(--paint)"/>
        <g v-for="n in 4" :key="n" :transform="'translate('+(n*17-12)+' 13)'">
          <rect width="11" height="8" rx=".4" fill="#f4f8fc"/>
          <path d="M1 1h4v6H1zm5 0h4v6H6z" fill="#465970"/>
          <path d="M1 5h4v2H1zm5 0h4v2H6z" fill="#7088a5"/>
        </g>
      </g>
      <g transform="skewY(26.565)">
        <path fill="#edf1f6" d="M0 0 32-16 64 0v38H0z"/>
        <path fill="#c8d0dc" d="M0 34h64v4H0z"/>
        <path fill="var(--light)" d="M0 5h64v4H0z"/>
        <path d="M27-4h10m-10 2h10m-10 2h10" stroke="#9caabc" stroke-width="1.5"/>
        <g v-for="n in (index%3===2 ? 1 : 2)" :key="n"
           :transform="'translate('+(n===1 ? 7 : 35)+' 13) scale('+(index%3===2 ? 2.25 : 1)+' 1)'">
          <path fill="#526277" d="M0 0h22v25H0z"/>
          <path fill="#2a384b" d="M2 1h18v24H2z"/>
          <path fill="#8190a2" :d="'M2 1h18v'+(n===1? 7:18)+'H2z'"/>
          <path v-for="k in (n===1?2:5)" :key="k" :d="'M2 '+(3*k)+'h18'" stroke="#c3cdd8" stroke-width=".7"/>
          <path fill="var(--paint)" d="M-1-1h24v3H-1z"/>
          <path d="M-1 25v-7m24 7v-7" stroke="#efa34b" stroke-width="2"/>
        </g>
      </g>
      <path d="M-3-1 71-38h34L32-1Z" fill="var(--light)"/>
      <path d="M32-1 105-38l35 35-74 37Z" fill="var(--paint)"/>
      <path v-for="n in 10" :key="n" :d="'M'+(n*7-3)+' '+(-1-n*3.5)+'h35l34 35'"
            fill="none" stroke="white" stroke-opacity=".3" stroke-width="1.4"/>
      <path d="M-3-1h35l34 35 74-37v4L66 38 32 3H-3z" fill="var(--edge)"/>
      <g v-if="index%3===2" transform="matrix(1 -.5 .82 .82 57 7)">
        <rect width="53" height="16" fill="#315163" stroke="#d3e4ef"/>
        <path d="M0 8h53M9 0v16M18 0v16M27 0v16M36 0v16M45 0v16" stroke="#8eb7cb"/>
      </g>
    </g>
    <g v-for="(xy,i) in [[107,108],[122,101],[137,94],[122,87],[46,111],[32,104]]" :key="i"
       :transform="'translate('+xy.join(' ')+')'">
      <path d="M-7-3.5 0-7l7 3.5L0 0z" fill="#ffd99a"/>
      <path d="M0 0 7-3.5v13L0 13Z" fill="#c48245"/>
      <path d="M0 0-7-3.5v13L0 13Z" fill="#edb064"/>
      <path d="m3-5-7 3.5v5" fill="none" stroke="#fff0c6" stroke-width="2"/>
    </g>
    <g v-for="(xy,i) in [[165,74],[174,81],[15,82]]" :key="i" :transform="'translate('+xy.join(' ')+')'">
      <path d="M0 0v-10" stroke="#a2805c" stroke-width="2"/>
      <path d="M0-24Q-15-2 0-5 13-4 0-24" fill="#67a489"/>
      <path d="M0-24V-5Q13-4 0-24" fill="#41866f"/>
    </g>
  </svg>
</template>
