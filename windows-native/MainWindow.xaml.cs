using System.Windows;
using Chase.Windows.ViewModels;
namespace Chase.Windows;
public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
        DataContext = new MainViewModel();
    }
}
