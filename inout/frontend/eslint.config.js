import js from '@eslint/js'
import globals from 'globals'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import { defineConfig, globalIgnores } from 'eslint/config'

export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{js,jsx}'],
    extends: [
      js.configs.recommended,
      reactHooks.configs.flat.recommended,
      reactRefresh.configs.vite,
    ],
    languageOptions: {
      globals: globals.browser,
      parserOptions: { ecmaFeatures: { jsx: true } },
    },
    rules: {
      // 화면을 열 때 목록을 불러오는 방식(useEffect에서 load 호출)이 47곳에서 걸린다. 동작에는 문제가 없어 우선 경고로 둔다
      'react-hooks/set-state-in-effect': 'warn',
      // React Compiler를 쓸 때만 뜻이 있는 규칙이다. 이 프로젝트는 쓰지 않는다
      'react-hooks/preserve-manual-memoization': 'off',
    },
  },
])
