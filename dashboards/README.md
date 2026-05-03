# TradeSwift Dashboards

Esqueleto React + Vite + TypeScript + Tailwind para os dashboards do projeto TradeSwift.

A arquitetura segue a mesma convencao usada em `macroswift_dev/dashboards/`, mas sem nenhuma pagina de dominio nem pipeline de dados ainda. Adicione novas paginas em `src/pages/` e dados estaticos em `public/data/` conforme cada dashboard for sendo construido.

## Requisitos de ambiente

- Node.js: `^20.19.0` ou `>=22.12.0` (requisito do Vite atual)
- Recomendado: Node.js `22 LTS`
- npm: vem junto com o Node.js

Verifique no terminal:

```powershell
node -v
npm -v
```

## Como rodar

```powershell
cd dashboards
npm install
npm run dev
```

Depois abra http://localhost:5173/ no browser.

## Scripts

- `npm run dev` - inicia o Vite em modo desenvolvimento
- `npm run build` - type-check (`tsc -b`) + build de producao
- `npm run lint` - roda o ESLint
- `npm run preview` - serve a build de producao localmente

## Estrutura

```
dashboards/
  index.html
  package.json
  vite.config.ts
  tsconfig.json
  tsconfig.app.json
  tsconfig.node.json
  eslint.config.js
  public/
    vite.svg
    data/                    # JSONs estaticos (a serem gerados)
  src/
    main.tsx                 # bootstrap React + ThemeProvider + BrowserRouter
    App.tsx                  # rotas
    index.css                # entrypoint Tailwind + variantes dark
    assets/
      react.svg
    components/
      Layout.tsx             # sidebar + toggle de tema + <Outlet/>
    pages/
      Home.tsx               # placeholder inicial
    theme/
      ThemeContext.tsx       # provider de tema dark/light + paleta de graficos
    utils/                   # helpers (vazio)
```

## Adicionar um novo dashboard

1. Crie a pagina em `src/pages/MeuDashboard.tsx`.
2. Registre a rota em `src/App.tsx`.
3. Adicione o link no sidebar em `src/components/Layout.tsx`.
4. Se precisar de dados estaticos, coloque os JSONs em `public/data/` e consuma via `fetch('/data/...')`.
