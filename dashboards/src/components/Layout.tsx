import { Outlet } from 'react-router-dom'
import { useTheme } from '../theme/ThemeContext'

export default function Layout() {
  const { theme, toggle } = useTheme()

  return (
    <div className="flex h-screen bg-white text-gray-900 dark:bg-gray-950 dark:text-gray-100">
      {/* Sidebar */}
      <aside className="w-64 bg-gray-50 border-r border-gray-200 flex flex-col dark:bg-gray-900 dark:border-gray-800">
        <div className="p-6 border-b border-gray-200 dark:border-gray-800">
          <h1 className="text-xl font-bold tracking-tight text-gray-900 dark:text-white">TradeSwift</h1>
          <p className="text-xs mt-1 text-gray-500">Trading Dashboards</p>
        </div>
        <nav className="flex-1 p-4 space-y-1">
          {/* Navegacao sera adicionada conforme novas paginas forem criadas */}
        </nav>
        <div className="p-4 border-t space-y-3 border-gray-200 dark:border-gray-800">
          <button
            type="button"
            onClick={toggle}
            className="w-full inline-flex items-center justify-center gap-2 rounded-lg border px-3 py-2 text-xs font-medium transition-colors border-gray-200 bg-white hover:bg-gray-100 text-gray-700 dark:border-gray-700 dark:bg-gray-800 dark:hover:bg-gray-700 dark:text-gray-200"
            title={theme === 'dark' ? 'Trocar para modo claro' : 'Trocar para modo escuro'}
          >
            <span>{theme === 'dark' ? '☀️' : '🌙'}</span>
            {theme === 'dark' ? 'Modo claro' : 'Modo escuro'}
          </button>
          <p className="text-[10px] text-gray-500 text-center">tradeswift</p>
        </div>
      </aside>

      {/* Main content */}
      <main className="flex-1 overflow-auto">
        <Outlet />
      </main>
    </div>
  )
}
