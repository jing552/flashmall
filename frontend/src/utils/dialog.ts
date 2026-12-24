import { ElMessageBox } from 'element-plus'

export async function confirmDialog(
  message: string,
  title: string,
  type: 'warning' | 'info' | 'success' | 'error' = 'warning',
): Promise<boolean> {
  try {
    await ElMessageBox.confirm(message, title, {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type,
    })
    return true
  } catch {
    return false
  }
}
